package com.wealth.bss.serviceimplement;

import java.util.LinkedHashMap;
import java.util.Map;

// The nine research roles of AI Discover 2, in the order they look at a share (key to the name shown on the screen). The tenth role, the portfolio manager, ranks the researched shares.
final class Discover2Roles {

	static final Map<String, String> LABELS = new LinkedHashMap<>();

	static {
		LABELS.put("growth", "Growth scanner");
		LABELS.put("smart_money", "Smart-money scanner");
		LABELS.put("volume", "Volume scanner");
		LABELS.put("financial", "Financial analyst");
		LABELS.put("forensic", "Forensic analyst");
		LABELS.put("promoter", "Promoter analyst");
		LABELS.put("industry", "Industry analyst");
		LABELS.put("valuation", "Valuation analyst");
		LABELS.put("technical", "Technical analyst");
	}

	private Discover2Roles() {
	}
}
