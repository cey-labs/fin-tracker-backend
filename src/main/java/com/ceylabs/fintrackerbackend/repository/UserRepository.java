package com.ceylabs.fintrackerbackend.repository;

import com.ceylabs.fintrackerbackend.model.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Data Access Layer
 * */
@Repository
public interface UserRepository extends JpaRepository<User,Long> {

//    @Query("SELECT s FROM Student s WHERE s.email = ?1")
    Optional<User> findUserByEmail(String email);

    /** Makes other transactions that lock the same user wait until this one ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);
}
