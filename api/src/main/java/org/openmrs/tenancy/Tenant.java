/**
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.tenancy;

import java.util.Date;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A tenant known to this server. Its id is the first label of the tenant's host ({@code a} for
 * {@code a.example.org}) and the value stored in the {@code tenant_id} columns. Requests for a host
 * whose tenant is unknown or disabled get 404. The table is not tenant-filtered.
 */
@Entity
@Table(name = "tenant")
public class Tenant {

	@Id
	@Column(name = "tenant_id", length = 64)
	private String id;

	@Column(name = "name", nullable = false)
	private String name;

	@Column(name = "enabled", nullable = false)
	private boolean enabled = true;

	@Column(name = "date_created", nullable = false, updatable = false)
	private Date dateCreated = new Date();

	protected Tenant() {
	}

	public Tenant(String id, String name) {
		this.id = id;
		this.name = name;
	}

	public String getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public Date getDateCreated() {
		return dateCreated;
	}
}
