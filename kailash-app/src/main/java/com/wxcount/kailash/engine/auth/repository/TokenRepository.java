/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TokenRepository extends JpaRepository<TokenEntity, String> {

  Optional<TokenEntity> findByTokenHash(String tokenHash);

  @Query(
      """
      select new com.wxcount.kailash.engine.auth.repository.BearerIdentityRow(
                 t.tokenHash, t.expiresAt, u.id, u.username, u.role, u.tenantId)
      from TokenEntity t join UserEntity u on u.id = t.userId
      where t.tokenHash = :tokenHash and t.revokedAt is null
      """)
  Optional<BearerIdentityRow> findBearerIdentity(@Param("tokenHash") String tokenHash);

  List<TokenEntity> findByUserId(String userId);

  void deleteByExpiresAtBefore(Instant instant);

  void deleteByRevokedAtBefore(Instant instant);
}
