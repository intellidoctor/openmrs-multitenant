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

import jakarta.annotation.PostConstruct;

import org.hibernate.SessionFactory;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.AbstractCollectionEvent;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PreCollectionRecreateEvent;
import org.hibernate.event.spi.PreCollectionRecreateEventListener;
import org.hibernate.event.spi.PreCollectionRemoveEvent;
import org.hibernate.event.spi.PreCollectionRemoveEventListener;
import org.hibernate.event.spi.PreCollectionUpdateEvent;
import org.hibernate.event.spi.PreCollectionUpdateEventListener;
import org.hibernate.event.spi.PreDeleteEvent;
import org.hibernate.event.spi.PreDeleteEventListener;
import org.hibernate.event.spi.PreUpdateEvent;
import org.hibernate.event.spi.PreUpdateEventListener;
import org.hibernate.internal.SessionFactoryImpl;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Stops a tenant from changing rows it can see but doesn't own: the shared rows of the root tenant
 * ({@link TenantContext#SYSTEM}), such as "Unknown Location" or the admin user. A tenant session
 * that updates or deletes an entity whose stored {@code tenantId} is another tenant's, or changes
 * one of its owning collections (such as a user's roles or a location's tags), fails the flush with
 * {@link AccessDeniedException}. The root tenant may change every row. Entities without a
 * {@code tenantId}, such as concepts and global properties, are not checked, and neither are bulk
 * HQL or SQL statements, which bypass Hibernate's events.
 */
@Component
public class SharedRowWriteGuardListener implements PreUpdateEventListener, PreDeleteEventListener, PreCollectionUpdateEventListener, PreCollectionRemoveEventListener, PreCollectionRecreateEventListener {

	private static final String TENANT_PROPERTY = "tenantId";

	@Autowired
	private SessionFactory sessionFactory;

	@PostConstruct
	public void registerListener() {
		EventListenerRegistry registry = ((SessionFactoryImpl) sessionFactory).getServiceRegistry()
		        .getService(EventListenerRegistry.class);
		registry.getEventListenerGroup(EventType.PRE_UPDATE).appendListener(this);
		registry.getEventListenerGroup(EventType.PRE_DELETE).appendListener(this);
		registry.getEventListenerGroup(EventType.PRE_COLLECTION_UPDATE).appendListener(this);
		registry.getEventListenerGroup(EventType.PRE_COLLECTION_REMOVE).appendListener(this);
		registry.getEventListenerGroup(EventType.PRE_COLLECTION_RECREATE).appendListener(this);
	}

	@Override
	public boolean onPreUpdate(PreUpdateEvent event) {
		// the stored owner, since the state being written could have been altered in memory
		requireOwnTenant(event.getPersister(), ownerOf(event.getPersister(), event.getOldState()), event.getId());
		return false;
	}

	@Override
	public boolean onPreDelete(PreDeleteEvent event) {
		requireOwnTenant(event.getPersister(), ownerOf(event.getPersister(), event.getDeletedState()), event.getId());
		return false;
	}

	@Override
	public void onPreUpdateCollection(PreCollectionUpdateEvent event) {
		checkCollectionOwner(event);
	}

	@Override
	public void onPreRemoveCollection(PreCollectionRemoveEvent event) {
		checkCollectionOwner(event);
	}

	@Override
	public void onPreRecreateCollection(PreCollectionRecreateEvent event) {
		checkCollectionOwner(event);
	}

	/**
	 * An inverse collection writes no rows of its owner (the other side does, and is checked as its own
	 * entity), so a tenant may still add its location under a shared parent location.
	 */
	private void checkCollectionOwner(AbstractCollectionEvent event) {
		Object owner = event.getAffectedOwnerOrNull();
		if (owner == null || event.getCollectionPersister().isInverse()) {
			return;
		}
		EntityPersister persister = event.getCollectionPersister().getOwnerEntityPersister();
		int index = tenantIndex(persister);
		if (index >= 0) {
			requireOwnTenant(persister, persister.getValue(owner, index), event.getAffectedOwnerIdOrNull());
		}
	}

	private static Object ownerOf(EntityPersister persister, Object[] state) {
		int index = tenantIndex(persister);
		return index < 0 || state == null ? null : state[index];
	}

	private static int tenantIndex(EntityPersister persister) {
		String[] names = persister.getPropertyNames();
		for (int i = 0; i < names.length; i++) {
			if (TENANT_PROPERTY.equals(names[i])) {
				return i;
			}
		}
		return -1;
	}

	private static void requireOwnTenant(EntityPersister persister, Object owner, Object id) {
		String tenant = TenantContext.get();
		if (owner == null || TenantContext.SYSTEM.equals(tenant) || tenant.equals(owner)) {
			return;
		}
		throw new AccessDeniedException(persister.getEntityName() + " " + id
		        + " belongs to another tenant and can't be changed by tenant " + tenant);
	}
}
