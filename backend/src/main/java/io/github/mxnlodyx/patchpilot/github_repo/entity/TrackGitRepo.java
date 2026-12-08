package io.github.mxnlodyx.patchpilot.github_repo.entity;

import java.time.Instant;
import java.util.UUID;

import io.github.mxnlodyx.patchpilot.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(
        name = "tracked_repositories",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_tracked_repositories_user_repo",
                columnNames = {"user_id", "github_repo_id"}))
public class TrackGitRepo {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "github_repo_id", nullable = false)
    private Long githubRepoId;

    @Column(name = "full_name", nullable = false, columnDefinition = "TEXT")
    private String fullName;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TrackGitRepo() {
    }

    public TrackGitRepo(User user, Long githubRepoId, String fullName) {
        this.user = user;
        this.githubRepoId = githubRepoId;
        this.fullName = fullName;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public Long getGithubRepoId() {
        return githubRepoId;
    }

    public String getFullName() {
        return fullName;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
