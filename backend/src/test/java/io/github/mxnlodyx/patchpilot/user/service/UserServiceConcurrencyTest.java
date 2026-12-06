package io.github.mxnlodyx.patchpilot.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.mxnlodyx.patchpilot.user.repository.UserRepository;

@SpringBootTest(properties = {
    "spring.security.oauth2.client.registration.github.client-id=test-client",
    "spring.security.oauth2.client.registration.github.client-secret=test-secret"
})
class UserServiceConcurrencyTest {

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void concurrentFirstLoginsUseTheSameUser() throws Exception {
        UUID testId = UUID.randomUUID();
        long githubId = testId.getMostSignificantBits() | Long.MIN_VALUE;
        String username = "race-test-" + testId;
        var transaction = new TransactionTemplate(transactionManager);

        try (var executor = Executors.newSingleThreadExecutor()) {
            ConcurrentLogins logins = transaction.execute(status -> {
                UUID firstUserId = userService
                        .upsertGithubUser(githubId, username, null, null, null)
                        .getId();
                userRepository.flush();
                int firstBackendPid = backendPid();
                var secondBackendPid = new CompletableFuture<Integer>();

                Future<UUID> secondLogin = executor.submit(() -> transaction.execute(secondStatus -> {
                    jdbc.execute("SET LOCAL statement_timeout = '15s'");
                    secondBackendPid.complete(backendPid());
                    return userService.upsertGithubUser(githubId, username, null, null, null).getId();
                }));

                // Keep the first transaction open until PostgreSQL confirms the second is waiting on it.
                await().alias("second login waits for the first transaction")
                        .atMost(Duration.ofSeconds(10))
                        .pollInSameThread()
                        .until(() -> {
                            Integer waitingPid = secondBackendPid.getNow(null);
                            return waitingPid != null && Boolean.TRUE.equals(jdbc.queryForObject(
                                    "SELECT ? = ANY(pg_blocking_pids(?))",
                                    Boolean.class, firstBackendPid, waitingPid));
                        });

                return new ConcurrentLogins(firstUserId, secondLogin);
            });

            assertThat(logins.firstUserId()).isNotNull();
            assertThat(logins.secondLogin().get(15, TimeUnit.SECONDS)).isEqualTo(logins.firstUserId());
            assertThat(jdbc.queryForList(
                    "SELECT id FROM users WHERE github_id = ?", UUID.class, githubId))
                    .containsExactly(logins.firstUserId());
        } finally {
            jdbc.update("DELETE FROM users WHERE github_id = ? AND github_username = ?", githubId, username);
        }
    }

    private int backendPid() {
        return jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
    }

    private record ConcurrentLogins(UUID firstUserId, Future<UUID> secondLogin) {
    }
}
