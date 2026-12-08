package com.wealth.bss.nexus.serviceimple;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import com.wealth.bss.config.KafkaClusters;
import com.wealth.bss.config.KafkaEndpoint;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusEventService;
import com.wealth.common.logger.KarthiLogger;

import jakarta.annotation.PreDestroy;

// Producers per purpose and one consumer (group wealth-nexus) per Kafka cluster, all on one background thread. Cache refreshes go to money-events, Gmail reads
// to cmd-transactions, broker fetches to cmd-investments; a request that fails in its handler is parked on dead-letters. Each is built from the cluster the
// Environment screen chose for that purpose and rebuilt when it changes. A broker that does not answer never blocks a request: sends are bounded to a few
// seconds and report false, and a consumer only counts as connected once Kafka has given it partitions.
@Service
public class NexusEventServiceImple implements IfNexusEventService {

	private static final KarthiLogger LOGGER = new KarthiLogger(NexusEventServiceImple.class);

	// The purposes this copy listens to.
	private static final List<String> LISTENED = List.of(WealthServiceConstants.KAFKA_PURPOSE_MONEY, WealthServiceConstants.KAFKA_PURPOSE_TRANSACTIONS,
			WealthServiceConstants.KAFKA_PURPOSE_INVESTMENTS);

	private final KafkaClusters clusters;
	private final LongSupplier clock;
	private final Function<Map<String, Object>, Producer<String, String>> producerFactory;
	private final Function<Map<String, Object>, org.apache.kafka.clients.consumer.Consumer<String, String>> consumerFactory;
	private volatile Consumer<String> handler = payload -> {
	};
	private volatile Consumer<String> gmailHandler = payload -> {
	};
	private volatile Consumer<String> brokerHandler = payload -> {
	};
	private volatile Thread thread;
	private volatile boolean running;
	// By cluster signature: when its consumer last held partitions.
	private final Map<String, Long> connectedAt = new ConcurrentHashMap<>();
	private final Map<String, Producer<String, String>> producers = new HashMap<>();
	private final Map<String, String> producerSignatures = new HashMap<>();
	private boolean complained;
	// By purpose: sends that failed in a row, and until when publish answers false at once.
	private final Map<String, Integer> sendFailures = new ConcurrentHashMap<>();
	private final Map<String, Long> breakerOpenUntil = new ConcurrentHashMap<>();

	// The sync worker copy never joins the Kafka group, so cache refreshes meant for the API copy are not taken by it.
	private boolean listens = true;

	@Autowired
	public NexusEventServiceImple(KafkaClusters clusters, @org.springframework.beans.factory.annotation.Value("${WEALTH_SYNC_ROLE:all}") String syncRole) {
		this(clusters, System::currentTimeMillis, NexusEventServiceImple::newProducer, NexusEventServiceImple::newConsumer);
		this.listens = !WealthServiceConstants.SYNC_ROLE_WORKER.equalsIgnoreCase(syncRole);
	}

	NexusEventServiceImple(KafkaEndpoint kafka, LongSupplier clock, Function<Map<String, Object>, Producer<String, String>> producerFactory,
			Function<Map<String, Object>, org.apache.kafka.clients.consumer.Consumer<String, String>> consumerFactory) {
		this(new KafkaClusters(kafka), clock, producerFactory, consumerFactory);
	}

	NexusEventServiceImple(KafkaClusters clusters, LongSupplier clock, Function<Map<String, Object>, Producer<String, String>> producerFactory,
			Function<Map<String, Object>, org.apache.kafka.clients.consumer.Consumer<String, String>> consumerFactory) {
		this.clusters = clusters;
		this.clock = clock;
		this.producerFactory = producerFactory;
		this.consumerFactory = consumerFactory;
	}

	private static Producer<String, String> newProducer(Map<String, Object> props) {
		return new KafkaProducer<>(props);
	}

	private static org.apache.kafka.clients.consumer.Consumer<String, String> newConsumer(Map<String, Object> props) {
		return new KafkaConsumer<>(props);
	}

	@Override
	public void onRefresh(Consumer<String> handler) {
		this.handler = handler;
	}

	@Override
	public void onGmailSync(Consumer<String> handler) {
		this.gmailHandler = handler;
	}

	@Override
	public void onBrokerSync(Consumer<String> handler) {
		this.brokerHandler = handler;
	}

	@Override
	public boolean publishBrokerSync(String userId, String payload) {
		return publish(WealthServiceConstants.KAFKA_PURPOSE_INVESTMENTS, userId, payload, WealthServiceConstants.KAFKA_EVENT_BROKER_SYNC);
	}

	@Override
	public boolean publishRefresh(String cacheKey, String payload) {
		return publish(WealthServiceConstants.KAFKA_PURPOSE_MONEY, cacheKey, payload, WealthServiceConstants.KAFKA_EVENT_CACHE_REFRESH);
	}

	@Override
	public boolean publishGmailSync(String userId, String payload) {
		return publish(WealthServiceConstants.KAFKA_PURPOSE_TRANSACTIONS, userId, payload, WealthServiceConstants.KAFKA_EVENT_GMAIL_SYNC);
	}

	private boolean publish(String purpose, String key, String payload, String eventType) {
		KafkaClusters.Target target = clusters.forPurpose(purpose);
		long now = clock.getAsLong();
		if (!target.usable() || now - connectedAt.getOrDefault(signature(target), 0L) > WealthServiceConstants.KAFKA_CONSUMER_ALIVE_MILLIS
				|| now < breakerOpenUntil.getOrDefault(purpose, 0L) || missing.contains(KafkaClusters.PURPOSES.get(purpose))) {
			return false;
		}
		try {
			ProducerRecord<String, String> record = new ProducerRecord<>(KafkaClusters.PURPOSES.get(purpose), key, payload);
			record.headers().add(WealthServiceConstants.KAFKA_HEADER_EVENT, eventType.getBytes(StandardCharsets.UTF_8));
			producer(purpose, target).send(record).get(WealthServiceConstants.KAFKA_SEND_TIMEOUT_MS, TimeUnit.MILLISECONDS);
			sendFailures.remove(purpose);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		} catch (Exception e) {
			int failed = sendFailures.merge(purpose, 1, Integer::sum);
			if (failed >= WealthServiceConstants.KAFKA_BREAKER_FAILURES) {
				breakerOpenUntil.put(purpose, clock.getAsLong() + WealthServiceConstants.KAFKA_BREAKER_PAUSE_MILLIS);
				sendFailures.remove(purpose);
			}
			LOGGER.warn("Kafka did not take the " + eventType + " request (" + e.getClass().getSimpleName() + "); the BSS does the work itself");
			return false;
		}
	}

	// Starts the consumer thread once the application is up; nothing connects while Kafka is Inactive or not configured.
	@EventListener(ApplicationReadyEvent.class)
	public void start() {
		if (running || !listens) {
			return;
		}
		running = true;
		thread = new Thread(this::loop, "nexus-kafka");
		thread.setDaemon(true);
		thread.start();
	}

	@PreDestroy
	public void stop() {
		running = false;
		Thread worker = thread;
		if (worker != null) {
			worker.interrupt();
		}
		closeProducers();
	}

	// Changes when the servers or the sign-in change, so the producer and consumer are rebuilt.
	private static String signature(KafkaClusters.Target target) {
		return target.servers() + "|" + target.properties().get("sasl.jaas.config");
	}

	// The consumer of this cluster signature holds partitions now.
	void markConnected(String signature) {
		connectedAt.put(signature, clock.getAsLong());
	}

	String signatureOf(String purpose) {
		return signature(clusters.forPurpose(purpose));
	}

	// A consumer, the topics wanted on its cluster (rebuilt when they change), the ones that exist and are followed now, and when that was last checked.
	private record Listener(org.apache.kafka.clients.consumer.Consumer<String, String> consumer, List<String> topics, AtomicReference<List<String>> followed, AtomicLong checkedAt) {
	}

	// Topics found missing on their cluster at the last check; nothing is sent to them and no consumer follows them until they exist.
	private final Set<String> missing = ConcurrentHashMap.newKeySet();

	// Once a minute asks the cluster which wanted topics exist and follows only those; a cluster that does not answer keeps the last choice.
	private void checkTopics(Listener held) {
		if (clock.getAsLong() - held.checkedAt().get() < WealthServiceConstants.KAFKA_TOPIC_CHECK_MILLIS) {
			return;
		}
		held.checkedAt().set(clock.getAsLong());
		Set<String> existing;
		try {
			existing = held.consumer().listTopics(Duration.ofMillis(WealthServiceConstants.KAFKA_SEND_TIMEOUT_MS)).keySet();
		} catch (RuntimeException e) {
			return;
		}
		List<String> now = new ArrayList<>();
		for (String topic : held.topics()) {
			if (existing.contains(topic)) {
				now.add(topic);
				missing.remove(topic);
			} else if (missing.add(topic)) {
				LOGGER.warn("Kafka topic " + topic + " does not exist on its cluster yet; it is not used until it is created");
			}
		}
		if (!now.equals(held.followed().get())) {
			held.followed().set(now);
			if (now.isEmpty()) {
				held.consumer().unsubscribe();
			} else {
				held.consumer().subscribe(now);
			}
		}
	}

	// The topics to follow on each usable cluster, by cluster signature; targets gets the cluster behind each signature.
	private Map<String, List<String>> wanted(Map<String, KafkaClusters.Target> targets) {
		Map<String, List<String>> topicsBySignature = new LinkedHashMap<>();
		for (String purpose : LISTENED) {
			KafkaClusters.Target target = clusters.forPurpose(purpose);
			if (target.usable()) {
				String signature = signature(target);
				targets.put(signature, target);
				topicsBySignature.computeIfAbsent(signature, k -> new ArrayList<>()).add(KafkaClusters.PURPOSES.get(purpose));
			}
		}
		return topicsBySignature;
	}

	private void loop() {
		Map<String, Listener> listeners = new HashMap<>();
		Map<String, Integer> failures = new HashMap<>();
		Map<String, Long> retryAt = new HashMap<>();
		while (running) {
			try {
				Map<String, KafkaClusters.Target> targets = new HashMap<>();
				Map<String, List<String>> wanted = wanted(targets);
				for (String signature : List.copyOf(listeners.keySet())) {
					Listener held = listeners.get(signature);
					if (!wanted.containsKey(signature) || !wanted.get(signature).equals(held.topics())) {
						close(held.consumer());
						listeners.remove(signature);
						connectedAt.remove(signature);
					}
				}
				if (wanted.isEmpty()) {
					pause(WealthServiceConstants.KAFKA_RETRY_MILLIS);
					continue;
				}
				long millis = Math.max(100, WealthServiceConstants.KAFKA_POLL_MILLIS / wanted.size());
				boolean polled = false;
				for (Map.Entry<String, List<String>> entry : wanted.entrySet()) {
					String signature = entry.getKey();
					if (clock.getAsLong() < retryAt.getOrDefault(signature, 0L)) {
						continue;
					}
					try {
						Listener held = listeners.get(signature);
						if (held == null) {
							org.apache.kafka.clients.consumer.Consumer<String, String> consumer = consumerFactory.apply(consumerProperties(targets.get(signature)));
							held = new Listener(consumer, entry.getValue(), new AtomicReference<>(List.of()), new AtomicLong());
							listeners.put(signature, held);
						}
						checkTopics(held);
						if (held.followed().get().isEmpty()) {
							continue;
						}
						ConsumerRecords<String, String> records = held.consumer().poll(Duration.ofMillis(millis));
						polled = true;
						if (!held.consumer().assignment().isEmpty()) {
							markConnected(signature);
							complained = false;
							failures.remove(signature);
						}
						for (ConsumerRecord<String, String> record : records) {
							handle(record);
						}
					} catch (RuntimeException e) {
						if (!complained) {
							complained = true;
							LOGGER.warn("A Kafka consumer stopped (" + e.getClass().getSimpleName() + "); it is retried every few seconds");
						}
						Listener broken = listeners.remove(signature);
						if (broken != null) {
							close(broken.consumer());
						}
						connectedAt.remove(signature);
						int failed = Math.min(failures.merge(signature, 1, Integer::sum), WealthServiceConstants.KAFKA_RETRY_DOUBLINGS + 1);
						failures.put(signature, failed);
						retryAt.put(signature, clock.getAsLong() + (WealthServiceConstants.KAFKA_RETRY_MILLIS << (failed - 1)));
					}
				}
				if (!polled) {
					pause(WealthServiceConstants.KAFKA_POLL_MILLIS);
				}
			} catch (RuntimeException e) {
				LOGGER.warn("The Kafka loop hit " + e.getClass().getSimpleName() + "; it carries on");
				pause(WealthServiceConstants.KAFKA_RETRY_MILLIS);
			}
		}
		listeners.values().forEach(held -> close(held.consumer()));
	}

	// Only refresh, Gmail and broker requests are handled; a failing handler never stops the consumer and its request is parked on dead-letters.
	void handle(ConsumerRecord<String, String> record) {
		Header header = record.headers().lastHeader(WealthServiceConstants.KAFKA_HEADER_EVENT);
		if (header == null) {
			return;
		}
		String event = new String(header.value(), StandardCharsets.UTF_8);
		Consumer<String> target = WealthServiceConstants.KAFKA_EVENT_CACHE_REFRESH.equals(event) ? handler : WealthServiceConstants.KAFKA_EVENT_GMAIL_SYNC.equals(event) ? gmailHandler
				: WealthServiceConstants.KAFKA_EVENT_BROKER_SYNC.equals(event) ? brokerHandler : null;
		if (target == null) {
			return;
		}
		try {
			target.accept(record.value());
		} catch (RuntimeException e) {
			LOGGER.warn("A " + event + " request could not be handled (" + e.getClass().getSimpleName() + ")");
			park(record, event, e);
		}
	}

	// Best effort: the request, its type, the topic it came from and the error class go to dead-letters; a failure here is only logged.
	private void park(ConsumerRecord<String, String> record, String event, RuntimeException error) {
		String purpose = WealthServiceConstants.KAFKA_PURPOSE_DEAD_LETTERS;
		KafkaClusters.Target target = clusters.forPurpose(purpose);
		if (!target.usable() || clock.getAsLong() < breakerOpenUntil.getOrDefault(purpose, 0L)) {
			return;
		}
		try {
			ProducerRecord<String, String> parked = new ProducerRecord<>(KafkaClusters.PURPOSES.get(purpose), record.key(), record.value());
			parked.headers().add(WealthServiceConstants.KAFKA_HEADER_EVENT, event.getBytes(StandardCharsets.UTF_8));
			parked.headers().add(WealthServiceConstants.KAFKA_HEADER_FAILED_TOPIC, String.valueOf(record.topic()).getBytes(StandardCharsets.UTF_8));
			parked.headers().add(WealthServiceConstants.KAFKA_HEADER_FAILED_ERROR, error.getClass().getSimpleName().getBytes(StandardCharsets.UTF_8));
			producer(purpose, target).send(parked).get(WealthServiceConstants.KAFKA_SEND_TIMEOUT_MS, TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			breakerOpenUntil.put(purpose, clock.getAsLong() + WealthServiceConstants.KAFKA_BREAKER_PAUSE_MILLIS);
			LOGGER.warn("A failed " + event + " request could not be parked on dead-letters (" + e.getClass().getSimpleName() + ")");
		}
	}

	private Map<String, Object> consumerProperties(KafkaClusters.Target target) {
		Map<String, Object> props = target.properties();
		props.put("group.id", WealthServiceConstants.KAFKA_GROUP_NEXUS);
		props.put("key.deserializer", "org.apache.kafka.common.serialization.StringDeserializer");
		props.put("value.deserializer", "org.apache.kafka.common.serialization.StringDeserializer");
		props.put("enable.auto.commit", true);
		props.put("auto.offset.reset", "latest");
		props.put("max.poll.records", 10);
		props.put("allow.auto.create.topics", false);
		props.put("reconnect.backoff.ms", WealthServiceConstants.KAFKA_RECONNECT_BACKOFF_MS);
		props.put("reconnect.backoff.max.ms", WealthServiceConstants.KAFKA_RECONNECT_BACKOFF_MAX_MS);
		props.put("max.poll.interval.ms", WealthServiceConstants.KAFKA_MAX_POLL_INTERVAL_MS);
		props.put("request.timeout.ms", WealthServiceConstants.KAFKA_SEND_TIMEOUT_MS);
		props.put("default.api.timeout.ms", WealthServiceConstants.KAFKA_SEND_TIMEOUT_MS);
		return props;
	}

	private synchronized Producer<String, String> producer(String purpose, KafkaClusters.Target target) {
		String servers = signature(target);
		Producer<String, String> held = producers.get(purpose);
		if (held == null || !servers.equals(producerSignatures.get(purpose))) {
			closeProducer(held);
			Map<String, Object> props = target.properties();
			props.put("key.serializer", "org.apache.kafka.common.serialization.StringSerializer");
			props.put("value.serializer", "org.apache.kafka.common.serialization.StringSerializer");
			props.put("max.block.ms", WealthServiceConstants.KAFKA_SEND_TIMEOUT_MS);
			props.put("request.timeout.ms", WealthServiceConstants.KAFKA_SEND_TIMEOUT_MS);
			props.put("delivery.timeout.ms", WealthServiceConstants.KAFKA_SEND_TIMEOUT_MS + 2000);
			props.put("acks", "1");
			props.put("reconnect.backoff.ms", WealthServiceConstants.KAFKA_RECONNECT_BACKOFF_MS);
			props.put("reconnect.backoff.max.ms", WealthServiceConstants.KAFKA_RECONNECT_BACKOFF_MAX_MS);
			held = producerFactory.apply(props);
			producers.put(purpose, held);
			producerSignatures.put(purpose, servers);
		}
		return held;
	}

	private synchronized void closeProducers() {
		producers.values().forEach(this::closeProducer);
		producers.clear();
		producerSignatures.clear();
	}

	private void closeProducer(Producer<String, String> held) {
		if (held != null) {
			try {
				held.close(Duration.ofSeconds(1));
			} catch (RuntimeException e) {
				LOGGER.warn("The Kafka producer did not close cleanly");
			}
		}
	}

	private void close(org.apache.kafka.clients.consumer.Consumer<String, String> consumer) {
		if (consumer != null) {
			try {
				consumer.close(Duration.ofSeconds(1));
			} catch (RuntimeException e) {
				LOGGER.warn("The Kafka consumer did not close cleanly");
			}
		}
	}

	private void pause(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			running = false;
		}
	}
}
