package com.wealth.bss.nexus.serviceimple;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.config.KafkaEndpoint;

// The brokers are not needed here: a mock producer stands in, and a consumer record is built by hand. A real broker is tried in the local run.
class NexusEventServiceImpleTest {

	private KafkaEndpoint kafka;
	private final AtomicLong now = new AtomicLong(1_000_000);
	private MockProducer<String, String> producer;
	private NexusEventServiceImple events;

	@BeforeEach
	void setUp() {
		kafka = mock(KafkaEndpoint.class);
		when(kafka.isEnabled()).thenReturn(true);
		when(kafka.isConfigured()).thenReturn(true);
		when(kafka.current()).thenReturn("broker:9093");
		when(kafka.clientProperties("broker:9093")).thenAnswer(i -> new HashMap<String, Object>());
		producer = new MockProducer<>(true, new StringSerializer(), new StringSerializer());
		Function<java.util.Map<String, Object>, Producer<String, String>> producerFactory = props -> producer;
		Function<java.util.Map<String, Object>, Consumer<String, String>> consumerFactory = props -> mock(Consumer.class);
		events = new NexusEventServiceImple(kafka, now::get, producerFactory, consumerFactory);
	}

	// The consumer counts as connected once Kafka has given it partitions; the loop sets this, the test sets it through the field.
	private void consumerConnected() throws Exception {
		events.markConnected(events.signatureOf("money-events"));
	}

	@Test
	void aRefreshRequestGoesToTheMoneyTopicWithTheEventHeaderAndTheCacheKeyAsTheKey() throws Exception {
		consumerConnected();

		assertTrue(events.publishRefresh("wealth:nexus-totals:u1", "{\"name\":\"totals\"}"));

		assertEquals(1, producer.history().size());
		var sent = producer.history().get(0);
		assertEquals("wealth.money-events", sent.topic());
		assertEquals("wealth:nexus-totals:u1", sent.key());
		assertEquals("{\"name\":\"totals\"}", sent.value());
		assertEquals("cache.refresh", new String(sent.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8));
	}

	@Test
	void nothingIsSentWhenKafkaIsInactiveNotConfiguredOrTheConsumerIsNotConnected() throws Exception {
		assertFalse(events.publishRefresh("k", "p"), "the consumer is not connected yet");
		consumerConnected();
		when(kafka.isEnabled()).thenReturn(false);
		assertFalse(events.publishRefresh("k", "p"));
		when(kafka.isEnabled()).thenReturn(true);
		when(kafka.isConfigured()).thenReturn(false);
		assertFalse(events.publishRefresh("k", "p"));
		consumerConnected();
		when(kafka.isConfigured()).thenReturn(true);
		now.addAndGet(16_000);
		assertFalse(events.publishRefresh("k", "p"), "the consumer has not been connected for a while");

		assertEquals(0, producer.history().size());
	}

	@Test
	void aFailedSendReportsFalseSoTheBssRefreshesByItself() throws Exception {
		consumerConnected();
		MockProducer<String, String> failing = new MockProducer<>(false, new StringSerializer(), new StringSerializer());
		NexusEventServiceImple failingEvents = new NexusEventServiceImple(kafka, now::get, props -> failing, props -> mock(Consumer.class));
		failingEvents.markConnected(failingEvents.signatureOf("money-events"));
		AtomicReference<Boolean> result = new AtomicReference<>();
		Thread sender = new Thread(() -> result.set(failingEvents.publishRefresh("k", "p")));
		sender.start();
		Thread.sleep(200);
		failing.errorNext(new RuntimeException("broker gone"));
		sender.join(5000);

		assertEquals(false, result.get());
	}

	@Test
	void aGmailReadRequestGoesOutWithItsOwnEventHeaderAndComesBackToItsOwnHandler() throws Exception {
		consumerConnected();
		AtomicReference<String> gmail = new AtomicReference<>();
		AtomicReference<String> refresh = new AtomicReference<>();
		events.onGmailSync(gmail::set);
		events.onRefresh(refresh::set);

		assertTrue(events.publishGmailSync("u1", "{\"userId\":\"u1\",\"kind\":\"all\"}"));
		var sent = producer.history().get(0);
		assertEquals("wealth.cmd.transactions", sent.topic());
		assertEquals("u1", sent.key());
		assertEquals("gmail.sync", new String(sent.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8));

		ConsumerRecord<String, String> record = new ConsumerRecord<>("wealth.money-events", 0, 0, "u1", sent.value());
		record.headers().add("eventType", "gmail.sync".getBytes(StandardCharsets.UTF_8));
		events.handle(record);
		assertEquals(sent.value(), gmail.get());
		assertEquals(null, refresh.get(), "a Gmail request never reaches the refresh handler");
	}

	@Test
	void onlyRefreshMessagesAreHandledAndAFailingHandlerDoesNotStopTheConsumer() {
		AtomicReference<String> got = new AtomicReference<>();
		events.onRefresh(got::set);

		ConsumerRecord<String, String> refresh = new ConsumerRecord<>("wealth.money-events", 0, 0, "k", "payload");
		refresh.headers().add("eventType", "cache.refresh".getBytes(StandardCharsets.UTF_8));
		ConsumerRecord<String, String> other = new ConsumerRecord<>("wealth.money-events", 0, 1, "k", "other");
		other.headers().add("eventType", "payment.done".getBytes(StandardCharsets.UTF_8));
		ConsumerRecord<String, String> bare = new ConsumerRecord<>("wealth.money-events", 0, 2, "k", "bare");

		events.handle(other);
		events.handle(bare);
		assertEquals(null, got.get());
		events.handle(refresh);
		assertEquals("payload", got.get());

		events.onRefresh(payload -> {
			throw new IllegalStateException("boom");
		});
		events.handle(refresh);
		events.onRefresh(got::set);
		events.handle(refresh);
		assertEquals("payload", got.get(), "the next request is still handled");
	}

	@Test
	void theSyncWorkerCopyNeverJoinsTheKafkaGroup() throws Exception {
		NexusEventServiceImple worker = new NexusEventServiceImple(new com.wealth.bss.config.KafkaClusters(kafka), "worker");
		worker.start();
		Thread.sleep(300);
		org.mockito.Mockito.verify(kafka, org.mockito.Mockito.never()).isEnabled();
		worker.stop();
	}

	@Test
	void theMoneyEventsGoToTheClusterChosenOnTheScreenWithItsOwnSignIn() throws Exception {
		com.wealth.bss.config.KafkaClusters clusters = new com.wealth.bss.config.KafkaClusters(kafka);
		clusters.put(new com.wealth.bss.config.KafkaClusters.Cluster("ntail", "eu.example.com:9092", "PLAIN", "default", "pw", "", true));
		clusters.choose("money-events", "ntail");
		java.util.concurrent.atomic.AtomicReference<java.util.Map<String, Object>> built = new java.util.concurrent.atomic.AtomicReference<>();
		NexusEventServiceImple chosen = new NexusEventServiceImple(clusters, now::get, props -> {
			built.set(props);
			return producer;
		}, props -> mock(Consumer.class));
		chosen.markConnected(chosen.signatureOf("money-events"));

		assertTrue(chosen.publishRefresh("k", "p"));

		assertEquals("eu.example.com:9092", built.get().get("bootstrap.servers"));
		assertEquals("PLAIN", built.get().get("sasl.mechanism"));
		assertEquals(1, producer.history().size());
		clusters.put(new com.wealth.bss.config.KafkaClusters.Cluster("ntail", "eu.example.com:9092", "PLAIN", "default", "pw", "", false));
		assertFalse(chosen.publishRefresh("k", "p"), "the chosen cluster is Inactive");
	}

	@Test
	void aBrokerFetchRequestGoesOutWithItsOwnEventHeaderAndComesBackToItsOwnHandler() throws Exception {
		consumerConnected();
		AtomicReference<String> broker = new AtomicReference<>();
		AtomicReference<String> refresh = new AtomicReference<>();
		events.onBrokerSync(broker::set);
		events.onRefresh(refresh::set);

		assertTrue(events.publishBrokerSync("u1", "u1"));
		var sent = producer.history().get(0);
		assertEquals("wealth.cmd.investments", sent.topic());
		assertEquals("u1", sent.key());
		assertEquals("broker.sync", new String(sent.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8));

		ConsumerRecord<String, String> record = new ConsumerRecord<>("wealth.money-events", 0, 0, "u1", sent.value());
		record.headers().add("eventType", "broker.sync".getBytes(StandardCharsets.UTF_8));
		events.handle(record);
		assertEquals("u1", broker.get());
		assertEquals(null, refresh.get(), "a broker request never reaches the refresh handler");
	}

	@Test
	@SuppressWarnings("unchecked")
	void afterTwoFailedSendsPublishAnswersFalseAtOnceUntilThePauseEnds() throws Exception {
		Producer<String, String> boom = org.mockito.Mockito.mock(Producer.class);
		org.mockito.Mockito.when(boom.send(org.mockito.ArgumentMatchers.any(org.apache.kafka.clients.producer.ProducerRecord.class))).thenThrow(new RuntimeException("broker gone"));
		NexusEventServiceImple breaking = new NexusEventServiceImple(kafka, now::get, props -> boom, props -> mock(Consumer.class));
		breaking.markConnected(breaking.signatureOf("money-events"));

		assertEquals(false, breaking.publishRefresh("k", "p"));
		assertEquals(false, breaking.publishRefresh("k", "p"));
		assertEquals(false, breaking.publishRefresh("k", "p"));
		org.mockito.Mockito.verify(boom, org.mockito.Mockito.times(2)).send(org.mockito.ArgumentMatchers.any(org.apache.kafka.clients.producer.ProducerRecord.class));

		now.addAndGet(31_000);
		breaking.markConnected(breaking.signatureOf("money-events"));
		breaking.publishRefresh("k", "p");
		org.mockito.Mockito.verify(boom, org.mockito.Mockito.times(3)).send(org.mockito.ArgumentMatchers.any(org.apache.kafka.clients.producer.ProducerRecord.class));
	}

	@Test
	void aRequestThatFailsInItsHandlerIsParkedOnTheDeadLettersTopic() {
		events.onGmailSync(payload -> {
			throw new IllegalStateException("boom");
		});
		ConsumerRecord<String, String> record = new ConsumerRecord<>("wealth.cmd.transactions", 0, 0, "u1", "{\"userId\":\"u1\"}");
		record.headers().add("eventType", "gmail.sync".getBytes(StandardCharsets.UTF_8));

		events.handle(record);

		assertEquals(1, producer.history().size());
		var parked = producer.history().get(0);
		assertEquals("wealth.dlt", parked.topic());
		assertEquals("u1", parked.key());
		assertEquals("{\"userId\":\"u1\"}", parked.value());
		assertEquals("wealth.cmd.transactions", new String(parked.headers().lastHeader("failedTopic").value(), StandardCharsets.UTF_8));
		assertEquals("IllegalStateException", new String(parked.headers().lastHeader("failedError").value(), StandardCharsets.UTF_8));
	}

	@Test
	void eachKindOfRequestGoesToTheClusterChosenForItsOwnTopic() throws Exception {
		com.wealth.bss.config.KafkaClusters clusters = new com.wealth.bss.config.KafkaClusters(kafka);
		clusters.put(new com.wealth.bss.config.KafkaClusters.Cluster("ntail", "eu.example.com:9092", "PLAIN", "default", "pw", "", true));
		clusters.choose("cmd-investments", "ntail");
		java.util.List<String> servers = new java.util.ArrayList<>();
		NexusEventServiceImple split = new NexusEventServiceImple(clusters, now::get, props -> {
			servers.add(String.valueOf(props.get("bootstrap.servers")));
			return producer;
		}, props -> mock(Consumer.class));
		split.markConnected(split.signatureOf("money-events"));
		split.markConnected(split.signatureOf("cmd-investments"));

		assertTrue(split.publishRefresh("k", "p"));
		assertTrue(split.publishBrokerSync("u1", "u1"));

		assertEquals(2, servers.size());
		assertEquals("eu.example.com:9092", servers.get(1));
		assertEquals("wealth.money-events", producer.history().get(0).topic());
		assertEquals("wealth.cmd.investments", producer.history().get(1).topic());
	}

	@Test
	@SuppressWarnings("unchecked")
	void aTopicThatDoesNotExistYetIsNotFollowedAndNothingIsSentToIt() throws Exception {
		Consumer<String, String> consumer = mock(Consumer.class);
		when(consumer.listTopics(org.mockito.ArgumentMatchers.any(java.time.Duration.class))).thenReturn(java.util.Map.of("wealth.money-events", java.util.List.of()));
		when(consumer.poll(org.mockito.ArgumentMatchers.any(java.time.Duration.class))).thenReturn(org.apache.kafka.clients.consumer.ConsumerRecords.empty());
		when(consumer.assignment()).thenReturn(java.util.Set.of(new org.apache.kafka.common.TopicPartition("wealth.money-events", 0)));
		NexusEventServiceImple checking = new NexusEventServiceImple(kafka, System::currentTimeMillis, props -> producer, props -> consumer);
		checking.start();
		Thread.sleep(1500);
		checking.stop();

		org.mockito.Mockito.verify(consumer).subscribe(java.util.List.of("wealth.money-events"));
		org.mockito.Mockito.verify(consumer, never()).subscribe(java.util.List.of("wealth.money-events", "wealth.cmd.transactions", "wealth.cmd.investments"));
		assertTrue(checking.publishRefresh("k", "p"), "the existing topic still gets requests");
		assertFalse(checking.publishBrokerSync("u1", "u1"), "the missing topic gets nothing, so the BSS does the work");
		assertEquals(1, producer.history().size());
	}
}
