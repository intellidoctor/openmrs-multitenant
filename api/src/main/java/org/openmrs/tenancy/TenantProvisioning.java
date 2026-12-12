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

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.regex.Pattern;

import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.openmrs.Person;
import org.openmrs.PersonName;
import org.openmrs.Role;
import org.openmrs.User;
import org.openmrs.api.APIException;
import org.openmrs.api.context.Context;
import org.openmrs.api.context.Daemon;
import org.openmrs.util.RoleConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates tenants and their users for the operator. Only the root tenant may call it: tenants
 * create their own users through the user service, inside their own tenant.
 */
@Component
public class TenantProvisioning {

	/** A tenant id is the first label of the tenant's host. */
	public static final Pattern TENANT_ID = Pattern.compile("[a-z][a-z0-9-]{0,62}");

	private static Daemon.CallerKey daemonCallerKey;

	private final SessionFactory sessionFactory;

	private final PlatformTransactionManager transactionManager;

	/**
	 * The user to create in a tenant.
	 *
	 * @param roles names of existing roles; none may be or inherit the superuser role
	 */
	public record NewUser(String username, String password, String givenName, String familyName, String gender,
	        List<String> roles) {
	}

	@Autowired
	public TenantProvisioning(SessionFactory sessionFactory, PlatformTransactionManager transactionManager) {
		this.sessionFactory = sessionFactory;
		this.transactionManager = transactionManager;
	}

	/**
	 * Receives the {@link Daemon} caller key. Called only by {@link Daemon} during its initialization.
	 *
	 * @param callerKey the caller key issued by {@link Daemon}
	 */
	public static void setDaemonCallerKey(Daemon.CallerKey callerKey) {
		if (callerKey != null && daemonCallerKey == null) {
			daemonCallerKey = callerKey;
		}
	}

	/**
	 * @return true if the id can name a tenant: a valid host label other than the root tenant's
	 */
	public static boolean isValidTenantId(String id) {
		return id != null && TENANT_ID.matcher(id).matches() && !TenantContext.SYSTEM.equals(id);
	}

	/**
	 * @throws IllegalArgumentException if the id or name is invalid
	 * @throws IllegalStateException if the tenant already exists
	 */
	public Tenant createTenant(String id, String name) {
		requireRoot();
		if (!isValidTenantId(id)) {
			throw new IllegalArgumentException("Invalid tenant id: " + id);
		}
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("A tenant needs a name");
		}
		return new TransactionTemplate(transactionManager).execute(status -> {
			if (sessionFactory.getCurrentSession().find(Tenant.class, id) != null) {
				throw new IllegalStateException("Tenant already exists: " + id);
			}
			Tenant tenant = new Tenant(id, name.trim());
			sessionFactory.getCurrentSession().persist(tenant);
			return tenant;
		});
	}

	public List<Tenant> getTenants() {
		requireRoot();
		try (StatelessSession session = sessionFactory.openStatelessSession()) {
			return session.createQuery("from Tenant order by id", Tenant.class).list();
		}
	}

	/**
	 * Creates a user, and the person behind it, inside the tenant, as a daemon task: the duplicate
	 * username check and the stored tenant are then the tenant's, as when the tenant creates the user.
	 *
	 * @return the new user's uuid
	 * @throws IllegalArgumentException if the tenant or a role does not exist, or a role grants
	 *             superuser
	 * @throws APIException if OpenMRS refuses the user, for example a duplicate username or a weak
	 *             password
	 */
	public String createUser(String tenantId, NewUser newUser) {
		requireRoot();
		if (!isValidTenantId(tenantId) || !exists(tenantId)) {
			throw new IllegalArgumentException("No such tenant: " + tenantId);
		}
		try {
			return Daemon.runNewDaemonTask(() -> {
				// the daemon bound a root session before this task ran; the tenant's own replaces it
				Context.closeSession();
				TenantContext.set(tenantId);
				try {
					Context.openSession();
					return new TransactionTemplate(transactionManager).execute(status -> {
						// @TenantId stamping and second-level cache keys follow the session's tenant
						Object sessionTenant = sessionFactory.getCurrentSession().getTenantIdentifierValue();
						if (!tenantId.equals(sessionTenant)) {
							throw new IllegalStateException(
							        "Session of tenant " + sessionTenant + " for tenant " + tenantId);
						}
						return saveUser(newUser);
					});
				} finally {
					TenantContext.clear();
				}
			}, callerKey()).get();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new APIException("Interrupted while creating a user", e);
		} catch (ExecutionException e) {
			if (e.getCause() instanceof RuntimeException cause) {
				throw cause;
			}
			throw new APIException("Could not create the user", e.getCause());
		}
	}

	private String saveUser(NewUser newUser) {
		Person person = new Person();
		person.addName(new PersonName(newUser.givenName(), null, newUser.familyName()));
		person.setGender(newUser.gender());
		User user = new User(person);
		user.setUsername(newUser.username());
		for (String roleName : newUser.roles() == null ? List.<String> of() : newUser.roles()) {
			user.addRole(requireNonSuperuserRole(roleName));
		}
		Context.getPersonService().savePerson(person);
		return Context.getUserService().createUser(user, newUser.password()).getUuid();
	}

	/**
	 * Daemon tasks skip the role assignment checks, so the superuser role is refused here.
	 */
	private static Role requireNonSuperuserRole(String roleName) {
		Role role = Context.getUserService().getRole(roleName);
		if (role == null || !role.getRole().equals(roleName)) {
			throw new IllegalArgumentException("No such role: " + roleName);
		}
		boolean superuser = RoleConstants.SUPERUSER.equalsIgnoreCase(role.getRole())
		        || role.getAllParentRoles().stream().anyMatch(p -> RoleConstants.SUPERUSER.equalsIgnoreCase(p.getRole()));
		if (superuser) {
			throw new IllegalArgumentException("Role grants superuser: " + roleName);
		}
		return role;
	}

	private boolean exists(String tenantId) {
		try (StatelessSession session = sessionFactory.openStatelessSession()) {
			return session.get(Tenant.class, tenantId) != null;
		}
	}

	private static void requireRoot() {
		if (!TenantContext.SYSTEM.equals(TenantContext.get())) {
			throw new IllegalStateException("Only the root tenant provisions tenants");
		}
	}

	private static Daemon.CallerKey callerKey() {
		if (daemonCallerKey == null) {
			Daemon.ensureInitialized();
		}
		return daemonCallerKey;
	}
}
