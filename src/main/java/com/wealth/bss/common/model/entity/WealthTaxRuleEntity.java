package com.wealth.bss.common.model.entity;

// The rules of one regime for one tax year; rules is the JSON text kept in wealth_tax_rules.
public class WealthTaxRuleEntity {

	private String regime;
	private String rules;
	private boolean verified;

	public String getRegime() {
		return regime;
	}

	public void setRegime(String regime) {
		this.regime = regime;
	}

	public String getRules() {
		return rules;
	}

	public void setRules(String rules) {
		this.rules = rules;
	}

	public boolean isVerified() {
		return verified;
	}

	public void setVerified(boolean verified) {
		this.verified = verified;
	}
}
