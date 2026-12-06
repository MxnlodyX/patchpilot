
package io.github.mxnlodyx.patchpilot.user.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import io.github.mxnlodyx.patchpilot.user.entity.User;
import io.github.mxnlodyx.patchpilot.user.repository.UserRepository;

@Service
public class UserService {

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public User upsertGithubUser(
            Long githubId,
            String githubUsername,
            String email,
            String fullName,
            String avatarUrl
    ) {
        User user = userRepository.findByGithubId(githubId)
        .orElseGet(() -> {
            userRepository.insertIfAbsent(githubId, githubUsername, email, fullName, avatarUrl);
            return userRepository.findByGithubId(githubId).orElse(null);
        });
        if(!user.isActive()){
            throw new IllegalStateException("User account is disabled");
        }
        user.updateProfile(githubUsername, email, fullName, avatarUrl);
        return user;
    }
}
