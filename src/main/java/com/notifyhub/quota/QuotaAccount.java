package com.notifyhub.quota;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 只用來讀取。餘額一律以 {@link QuotaAccountRepository} 的條件式更新修改，因此沒有修改用的方法。
 */
@Entity
@Table(name = "quota_accounts")
class QuotaAccount {

	@Id
	private Long organizationId;

	private long available;

	private long reserved;

	private Instant updatedAt;

	protected QuotaAccount() {
	}

	long getAvailable() {
		return available;
	}

	long getReserved() {
		return reserved;
	}

}
