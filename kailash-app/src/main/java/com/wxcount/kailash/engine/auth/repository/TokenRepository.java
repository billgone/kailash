/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TokenRepository extends JpaRepository<TokenEntity, String> {

  Optional<TokenEntity> findByTokenHash(String tokenHash);

  List<TokenEntity> findByUserId(String userId);

  void deleteByExpiresAtBefore(Instant instant);

  void deleteByRevokedAtBefore(Instant instant);
}
