/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JpaCredentialGroupStore implements CredentialGroupStore {

  private final CredentialGroupRepository repository;

  @PersistenceContext private EntityManager entityManager;

  public JpaCredentialGroupStore(CredentialGroupRepository repository) {
    this.repository = repository;
  }

  @Override
  public Optional<GroupCredentials> find(
      String category, String instanceName, String tenantId, String username) {
    return repository
        .findByKey(category, instanceName, tenantId, username)
        .map(
            entity ->
                new GroupCredentials(
                    entity.getUsername(), entity.getPassword(), entity.getTenantId()));
  }

  @Transactional
  @Override
  public void create(
      String category, String instanceName, String tenantId, String username, String password) {
    if (tenantId == null
        && repository.findByKey(category, instanceName, null, username).isPresent()) {
      throw duplicatePlatformGroup(category, instanceName, username);
    }
    try {
      entityManager.persist(
          new CredentialGroupEntity(category, instanceName, tenantId, username, password, 0));

      entityManager.flush();
    } catch (RuntimeException ex) {
      DataIntegrityViolationException violation =
          SqliteConstraintViolations.asConstraintViolation(ex);
      if (violation != null) {
        throw violation;
      }
      throw ex;
    }
  }

  @Transactional
  @Override
  public void increment(String category, String instanceName, String tenantId, String username) {
    if (repository.incrementCount(category, instanceName, tenantId, username) == 0) {
      throw missingGroup(category, instanceName, tenantId, username);
    }
  }

  @Transactional
  @Override
  public boolean decrementAndRemoveIfZero(
      String category, String instanceName, String tenantId, String username) {
    if (repository.decrementCount(category, instanceName, tenantId, username) == 0) {
      throw missingGroup(category, instanceName, tenantId, username);
    }
    return repository.deleteIfZero(category, instanceName, tenantId, username) > 0;
  }

  @Transactional
  @Override
  public void delete(String category, String instanceName, String tenantId, String username) {
    repository.deleteByKey(category, instanceName, tenantId, username);
  }

  @Override
  public Set<String> list(String category, String instanceName) {
    return repository.findUsernamesByCategoryAndInstanceName(category, instanceName);
  }

  @Override
  public Set<String> findInstanceNames(String category, String tenantId, String username) {
    return repository.findInstanceNamesByCategoryAndTenantIdAndUsername(
        category, tenantId, username);
  }

  @Transactional
  @Override
  public void saveGroupHex(
      String category, String instanceName, String tenantId, String username, String hex) {
    if (repository.updateGroupHex(category, instanceName, tenantId, username, hex) == 0) {
      throw missingGroup(category, instanceName, tenantId, username);
    }
  }

  @Override
  public String findGroupHex(
      String category, String instanceName, String tenantId, String username) {
    return repository
        .findByKey(category, instanceName, tenantId, username)
        .map(CredentialGroupEntity::getGroupHex)
        .orElse(null);
  }

  private static DataIntegrityViolationException duplicatePlatformGroup(
      String category, String instanceName, String username) {
    return new DataIntegrityViolationException(
        "duplicate credential group (platform scope): "
            + category
            + "/"
            + instanceName
            + "/"
            + username);
  }

  private SystemException missingGroup(
      String category, String instanceName, String tenantId, String username) {
    return new SystemException(
        SystemErrorCode.ILLEGAL_STATE,
        "credential group does not exist: "
            + category
            + "/"
            + instanceName
            + "/"
            + (tenantId == null ? "<platform>" : tenantId)
            + "/"
            + username
            + " (inconsistent state, please investigate)");
  }
}
