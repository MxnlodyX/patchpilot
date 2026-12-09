package io.github.mxnlodyx.patchpilot.github_repo.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import io.github.mxnlodyx.patchpilot.github_repo.entity.TrackGitRepo;

public interface TrackGitRepoRepository extends JpaRepository<TrackGitRepo, UUID> {

    Optional<TrackGitRepo> findByUser_IdAndGithubRepoId(UUID userId, Long githubRepoId);
    Optional<TrackGitRepo> findByIdAndUser_Id(UUID id, UUID userId);

    @Modifying
    @Query(value = """
            INSERT INTO tracked_repositories (user_id, github_repo_id, full_name)
            VALUES (:userId, :githubRepoId, :fullName)
            ON CONFLICT (user_id, github_repo_id) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(
            @Param("userId") UUID userId,
            @Param("githubRepoId") Long githubRepoId,
            @Param("fullName") String fullName);
}
