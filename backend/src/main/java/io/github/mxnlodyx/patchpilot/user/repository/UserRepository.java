package io.github.mxnlodyx.patchpilot.user.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import io.github.mxnlodyx.patchpilot.user.entity.User;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByGithubId(Long githubId);

    // Prevent race conditions by using a native query to insert a user if it doesn't already exist
    @Modifying
    @Query(value = """
            INSERT INTO users (github_id, github_username, email, full_name, avatar_url)
            VALUES (:githubId, :githubUsername, :email, :fullName, :avatarUrl)
            ON CONFLICT (github_id) DO NOTHING
            """,nativeQuery = true)
        int insertIfAbsent(
            @Param("githubId") Long githubId,
            @Param("githubUsername") String githubUsername,
            @Param("email") String email,
            @Param("fullName") String fullName,
            @Param("avatarUrl") String avatarUrl
        );
}
