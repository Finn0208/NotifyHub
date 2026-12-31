package com.notifyhub.member;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "organizations")
class Organization {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private String name;

	private Instant createdAt;

	protected Organization() {
	}

	Organization(String name, Instant now) {
		this.name = name;
		this.createdAt = now;
	}

	Long getId() {
		return id;
	}

	String getName() {
		return name;
	}

}
