package com.wealth.bss.common.model.entity;

// One passkey of a user. credentialId, userHandle and publicKey are base64url text; the times are ISO text in UTC.
public class WealthPasskeyEntity {

	private String id;
	private String userId;
	private String credentialId;
	private String userHandle;
	private String publicKey;
	private long signCount;
	private String label;
	private String rpId;
	private String createdAt;
	private String lastUsedAt;

	public String getId() {
		return id;
	}

	public void setId(String id) {
		this.id = id;
	}

	public String getUserId() {
		return userId;
	}

	public void setUserId(String userId) {
		this.userId = userId;
	}

	public String getCredentialId() {
		return credentialId;
	}

	public void setCredentialId(String credentialId) {
		this.credentialId = credentialId;
	}

	public String getUserHandle() {
		return userHandle;
	}

	public void setUserHandle(String userHandle) {
		this.userHandle = userHandle;
	}

	public String getPublicKey() {
		return publicKey;
	}

	public void setPublicKey(String publicKey) {
		this.publicKey = publicKey;
	}

	public long getSignCount() {
		return signCount;
	}

	public void setSignCount(long signCount) {
		this.signCount = signCount;
	}

	public String getLabel() {
		return label;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	public String getRpId() {
		return rpId;
	}

	public void setRpId(String rpId) {
		this.rpId = rpId;
	}

	public String getCreatedAt() {
		return createdAt;
	}

	public void setCreatedAt(String createdAt) {
		this.createdAt = createdAt;
	}

	public String getLastUsedAt() {
		return lastUsedAt;
	}

	public void setLastUsedAt(String lastUsedAt) {
		this.lastUsedAt = lastUsedAt;
	}
}
