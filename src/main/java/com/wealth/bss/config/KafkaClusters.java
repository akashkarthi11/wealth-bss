package com.wealth.bss.config;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.AdminClient;
import org.springframework.stereotype.Component;

import com.wealth.common.logger.KarthiLogger;

// The Kafka clusters besides the deployed one (main, KafkaEndpoint) and the cluster each purpose is sent to. Kept in memory; EnvironmentSettings loads it from
// wealth_settings at boot and saves every change. A purpose with no choice, or whose cluster was removed, uses main.
@Component
public class KafkaClusters {

	private static final KarthiLogger LOGGER = new KarthiLogger(KafkaClusters.class);
	private static final int CHECK_SECONDS = 5;

	public static final String MAIN = "main";
	public static final Set<String> MECHANISMS = Set.of("SCRAM-SHA-256", "SCRAM-SHA-512", "PLAIN");
	// purpose -> topic, in the order the screen shows them. Used by the code: money-events, cmd-transactions, cmd-investments and dead-letters; the rest are reserved.
	public static final Map<String, String> PURPOSES = purposes();

	// A saved cluster. The password is plain here, in memory only; it is stored encrypted and never returned.
	public record Cluster(String name, String servers, String mechanism, String username, String password, String caPath, boolean enabled) {
	}

	// Where one purpose is sent now: whether to use it, its servers and the client properties.
	public interface Target {
		boolean usable();

		String servers();

		Map<String, Object> properties();
	}

	private final KafkaEndpoint main;
	private volatile Map<String, Cluster> clusters = Map.of();
	private volatile Map<String, String> choices = Map.of();

	public KafkaClusters(KafkaEndpoint main) {
		this.main = main;
	}

	private static Map<String, String> purposes() {
		Map<String, String> map = new LinkedHashMap<>();
		map.put("money-events", "wealth.money-events");
		map.put("changed-events", "wealth.evt.changed");
		map.put("cmd-transactions", "wealth.cmd.transactions");
		map.put("cmd-accounts", "wealth.cmd.accounts");
		map.put("cmd-investments", "wealth.cmd.investments");
		map.put("cmd-uploads", "wealth.cmd.uploads");
		map.put("cmd-advisor", "wealth.cmd.advisor");
		map.put("dead-letters", "wealth.dlt");
		return Collections.unmodifiableMap(map);
	}

	public List<Cluster> list() {
		return List.copyOf(clusters.values());
	}

	public Optional<Cluster> find(String name) {
		return Optional.ofNullable(clusters.get(name));
	}

	// Adds or replaces one cluster; a null password keeps the one it had.
	public synchronized void put(Cluster incoming) {
		Cluster old = clusters.get(incoming.name());
		String password = incoming.password() != null ? incoming.password() : old == null ? "" : old.password();
		Map<String, Cluster> copy = new LinkedHashMap<>(clusters);
		copy.put(incoming.name(), new Cluster(incoming.name(), incoming.servers(), incoming.mechanism(), incoming.username(), password, incoming.caPath(), incoming.enabled()));
		clusters = Collections.unmodifiableMap(copy);
		LOGGER.info("Kafka cluster saved by an admin");
	}

	// Removes one cluster; the purposes that used it go back to main. False when it was not there.
	public synchronized boolean remove(String name) {
		if (!clusters.containsKey(name)) {
			return false;
		}
		Map<String, Cluster> copy = new LinkedHashMap<>(clusters);
		copy.remove(name);
		clusters = Collections.unmodifiableMap(copy);
		Map<String, String> kept = new LinkedHashMap<>(choices);
		kept.values().removeIf(name::equals);
		choices = Collections.unmodifiableMap(kept);
		LOGGER.info("Kafka cluster removed by an admin");
		return true;
	}

	public Map<String, String> choices() {
		return choices;
	}

	public String clusterOf(String purpose) {
		String name = choices.get(purpose);
		return name != null && clusters.containsKey(name) ? name : MAIN;
	}

	// main or an empty name clears the choice.
	public synchronized void choose(String purpose, String cluster) {
		Map<String, String> copy = new LinkedHashMap<>(choices);
		if (cluster == null || cluster.isBlank() || MAIN.equals(cluster)) {
			copy.remove(purpose);
		} else {
			copy.put(purpose, cluster);
		}
		choices = Collections.unmodifiableMap(copy);
		LOGGER.info("Kafka purpose choice changed by an admin");
	}

	// Boot: the saved list and choices (a choice naming an unknown cluster is dropped).
	public synchronized void load(List<Cluster> saved, Map<String, String> savedChoices) {
		Map<String, Cluster> copy = new LinkedHashMap<>();
		for (Cluster cluster : saved) {
			copy.put(cluster.name(), cluster);
		}
		Map<String, String> kept = new LinkedHashMap<>();
		savedChoices.forEach((purpose, name) -> {
			if (PURPOSES.containsKey(purpose) && copy.containsKey(name)) {
				kept.put(purpose, name);
			}
		});
		clusters = Collections.unmodifiableMap(copy);
		choices = Collections.unmodifiableMap(kept);
	}

	public Target forPurpose(String purpose) {
		Cluster cluster = clusters.get(clusterOf(purpose));
		if (cluster == null) {
			return new Target() {
				@Override
				public boolean usable() {
					return main.isEnabled() && main.isConfigured();
				}

				@Override
				public String servers() {
					return main.current();
				}

				@Override
				public Map<String, Object> properties() {
					return main.clientProperties(main.current());
				}
			};
		}
		return new Target() {
			@Override
			public boolean usable() {
				return cluster.enabled() && !cluster.servers().isBlank();
			}

			@Override
			public String servers() {
				return cluster.servers();
			}

			@Override
			public Map<String, Object> properties() {
				return clientProperties(cluster);
			}
		};
	}

	// SASL over TLS when a username is set, with the login module the mechanism needs; an optional PEM file for a private certificate.
	public Map<String, Object> clientProperties(Cluster cluster) {
		Map<String, Object> props = new HashMap<>();
		props.put("bootstrap.servers", cluster.servers());
		if (!cluster.username().isBlank()) {
			String module = "PLAIN".equals(cluster.mechanism()) ? "org.apache.kafka.common.security.plain.PlainLoginModule" : "org.apache.kafka.common.security.scram.ScramLoginModule";
			props.put("security.protocol", "SASL_SSL");
			props.put("sasl.mechanism", cluster.mechanism());
			props.put("sasl.jaas.config", module + " required username=\"" + KafkaEndpoint.escape(cluster.username()) + "\" password=\"" + KafkaEndpoint.escape(cluster.password()) + "\";");
			if (cluster.caPath() != null && !cluster.caPath().isBlank()) {
				props.put("ssl.truststore.type", "PEM");
				props.put("ssl.truststore.location", cluster.caPath());
			}
		}
		return props;
	}

	// Asks the brokers who is in the cluster; UP when at least one answers in time.
	public boolean isUp(Cluster cluster) {
		Map<String, Object> props = clientProperties(cluster);
		props.put("request.timeout.ms", CHECK_SECONDS * 1000);
		props.put("default.api.timeout.ms", CHECK_SECONDS * 1000);
		try (AdminClient admin = AdminClient.create(props)) {
			return !admin.describeCluster().nodes().get(CHECK_SECONDS, TimeUnit.SECONDS).isEmpty();
		} catch (Exception e) {
			LOGGER.warn("Kafka cluster probe failed: " + e.getClass().getSimpleName());
			return false;
		}
	}
}
