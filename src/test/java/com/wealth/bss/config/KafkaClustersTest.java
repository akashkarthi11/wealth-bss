package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class KafkaClustersTest {

	private KafkaEndpoint main;
	private KafkaClusters clusters;

	@BeforeEach
	void setUp() {
		main = mock(KafkaEndpoint.class);
		clusters = new KafkaClusters(main);
	}

	private static KafkaClusters.Cluster cluster(String name, String password, boolean enabled) {
		return new KafkaClusters.Cluster(name, name + ".example.com:9092", "PLAIN", "default", password, "", enabled);
	}

	@Test
	void aSavedClusterIsFoundAndANullPasswordKeepsTheOldOne() {
		clusters.put(cluster("ntail", "first", true));
		clusters.put(cluster("ntail", null, true));
		assertEquals("first", clusters.find("ntail").orElseThrow().password());
		clusters.put(cluster("ntail", "second", true));
		assertEquals("second", clusters.find("ntail").orElseThrow().password());
		assertEquals(1, clusters.list().size());
	}

	@Test
	void removingAClusterSendsItsPurposesBackToMain() {
		clusters.put(cluster("ntail", "p", true));
		clusters.choose("money-events", "ntail");
		assertEquals("ntail", clusters.clusterOf("money-events"));
		assertTrue(clusters.remove("ntail"));
		assertEquals("main", clusters.clusterOf("money-events"));
		assertFalse(clusters.remove("ntail"), "a second remove finds nothing");
	}

	@Test
	void chooseMainOrEmptyClearsTheChoiceAndALoadDropsUnknownOnes() {
		clusters.put(cluster("ntail", "p", true));
		clusters.choose("cmd-accounts", "ntail");
		clusters.choose("cmd-accounts", "main");
		assertEquals("main", clusters.clusterOf("cmd-accounts"));
		clusters.choose("cmd-accounts", "ntail");
		clusters.choose("cmd-accounts", "");
		assertTrue(clusters.choices().isEmpty());

		clusters.load(List.of(cluster("a", "p", true)), Map.of("money-events", "a", "not-a-purpose", "a", "cmd-uploads", "zzz"));
		assertEquals(Map.of("money-events", "a"), clusters.choices());
	}

	@Test
	void aPurposeUsesMainUntilAnotherClusterIsChosenAndATurnedOffClusterIsNotUsable() {
		when(main.isEnabled()).thenReturn(true);
		when(main.isConfigured()).thenReturn(true);
		when(main.current()).thenReturn("main.example.com:9092");
		KafkaClusters.Target viaMain = clusters.forPurpose("money-events");
		assertTrue(viaMain.usable());
		assertEquals("main.example.com:9092", viaMain.servers());

		clusters.put(cluster("ntail", "p", false));
		clusters.choose("money-events", "ntail");
		KafkaClusters.Target viaNtail = clusters.forPurpose("money-events");
		assertEquals("ntail.example.com:9092", viaNtail.servers());
		assertFalse(viaNtail.usable(), "Inactive");
		clusters.put(cluster("ntail", null, true));
		assertTrue(clusters.forPurpose("money-events").usable());
	}

	@Test
	void theLoginModuleFollowsTheMechanismAndACertificateFileIsAddedOnlyWhenSet() {
		Map<String, Object> plain = clusters.clientProperties(new KafkaClusters.Cluster("a", "a.example.com:9092", "PLAIN", "default", "pw\"x", "", true));
		assertEquals("SASL_SSL", plain.get("security.protocol"));
		assertEquals("PLAIN", plain.get("sasl.mechanism"));
		assertTrue(plain.get("sasl.jaas.config").toString().startsWith("org.apache.kafka.common.security.plain.PlainLoginModule required username=\"default\" password=\"pw\\\"x\""));
		assertFalse(plain.containsKey("ssl.truststore.location"));

		Map<String, Object> scram = clusters.clientProperties(new KafkaClusters.Cluster("b", "b.example.com:9092", "SCRAM-SHA-512", "u", "p", "/etc/wealth/ca.pem", true));
		assertEquals("SCRAM-SHA-512", scram.get("sasl.mechanism"));
		assertTrue(scram.get("sasl.jaas.config").toString().contains("ScramLoginModule"));
		assertEquals("PEM", scram.get("ssl.truststore.type"));
		assertEquals("/etc/wealth/ca.pem", scram.get("ssl.truststore.location"));

		Map<String, Object> open = clusters.clientProperties(new KafkaClusters.Cluster("c", "c.example.com:9092", "PLAIN", "", "", "", true));
		assertFalse(open.containsKey("sasl.jaas.config"), "no username, no sign-in");
	}

	@Test
	void everyPurposeHasATopic() {
		assertEquals("wealth.money-events", KafkaClusters.PURPOSES.get("money-events"));
		assertEquals(8, KafkaClusters.PURPOSES.size());
	}
}
