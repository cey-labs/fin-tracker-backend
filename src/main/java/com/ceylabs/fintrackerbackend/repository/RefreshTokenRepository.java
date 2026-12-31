package com.ceylabs.fintrackerbackend.repository;

import com.ceylabs.fintrackerbackend.model.RefreshToken;
import com.ceylabs.fintrackerbackend.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {
    Optional<RefreshToken> findByToken(String token);

    void deleteByUser(User user);

    /** Stops all of the user's replaced tokens from working, even within their grace period. */
    @Modifying
    @Query("UPDATE RefreshToken rt SET rt.rotatedAt = null WHERE rt.user = :user AND rt.rotatedAt IS NOT NULL")
    void endGracePeriods(User user);

    @Modifying
    @Query("DELETE FROM RefreshToken rt WHERE rt.expiryDate < :now OR rt.revoked = true")
    void deleteExpiredAndRevoked(LocalDateTime now);
}
