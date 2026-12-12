/**
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs;

import jakarta.persistence.AssociationOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import org.hibernate.envers.Audited;
import org.openmrs.attribute.Attribute;
import org.openmrs.attribute.BaseAttribute;

/**
 * A value for a user-defined {@link ProviderAttributeType} that is stored on a {@link Provider}.
 *
 * @see Attribute
 * @since 1.9
 */
@Audited
@Entity
@Table(name = "provider_attribute")
@AssociationOverride(name = "owner", joinColumns = @JoinColumn(name = "provider_id", nullable = false))
@org.hibernate.annotations.Filter(name = "tenantFilter", condition = org.openmrs.tenancy.TenantContext.SHARED_OR_OWN)
public class ProviderAttribute extends BaseAttribute<ProviderAttributeType, Provider> implements Attribute<ProviderAttributeType, Provider> {

	@org.hibernate.envers.NotAudited
	@Column(name = "tenant_id", length = 64, nullable = false, updatable = false)
	private String tenantId = org.openmrs.tenancy.TenantContext.get();

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "provider_attribute_id")
	private Integer providerAttributeId;

	public Integer getProviderAttributeId() {
		return providerAttributeId;
	}

	public void setProviderAttributeId(Integer providerAttributeId) {
		this.providerAttributeId = providerAttributeId;
	}

	public Provider getProvider() {
		return getOwner();
	}

	public void setProvider(Provider provider) {
		setOwner(provider);
	}

	@Override
	public Integer getId() {
		return getProviderAttributeId();
	}

	@Override
	public void setId(Integer id) {
		setProviderAttributeId(id);
	}

}
