package io.github.mxnlodyx.patchpilot.scan.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchPreviewRequest.Selection;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse;

@Component
class VerifiedPatchPreviews {
    private static final Duration RETENTION = Duration.ofMinutes(15);
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final int MAX_ENTRIES = 32;

    private final Clock clock;
    private final LinkedHashMap<Key, Entry> previews = new LinkedHashMap<>();
    private long retainedBytes;

    VerifiedPatchPreviews() {
        this(Clock.systemUTC());
    }

    VerifiedPatchPreviews(Clock clock) {
        this.clock = clock;
    }

    synchronized void save(UUID scanId, UUID userId, List<Selection> selection, BatchPatchResponse preview) {
        String fingerprint = preview.previewFingerprint();
        if (fingerprint == null) return;

        long bytes = preview.files().stream().mapToLong(file ->
                2L * (file.before().length() + file.after().length() + file.path().length())).sum()
                + 1024L * (selection.size() + preview.upgrades().size() + preview.skipped().size() + preview.blockers().size());
        if (bytes > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "The patch is too large to hold for review. Select fewer dependencies and generate a new preview.");
        }

        Instant now = clock.instant();
        evictExpired(now);
        var key = new Key(scanId, userId, Set.copyOf(selection), fingerprint);
        Entry replaced = previews.remove(key);
        if (replaced != null) retainedBytes -= replaced.bytes();
        while (previews.size() >= MAX_ENTRIES || retainedBytes + bytes > MAX_BYTES) {
            retainedBytes -= previews.pollFirstEntry().getValue().bytes();
        }

        var snapshot = new BatchPatchResponse(preview.repository(), preview.branch(), preview.baseCommitSha(),
                List.copyOf(preview.upgrades()), List.copyOf(preview.skipped()), List.copyOf(preview.files()), List.of());
        previews.put(key, new Entry(snapshot, now.plus(RETENTION), bytes));
        retainedBytes += bytes;
    }

    synchronized Optional<BatchPatchResponse> find(UUID scanId, UUID userId, List<Selection> selection, String fingerprint) {
        evictExpired(clock.instant());
        return Optional.ofNullable(previews.get(new Key(scanId, userId, Set.copyOf(selection), fingerprint)))
                .map(Entry::preview);
    }

    private void evictExpired(Instant now) {
        var entries = previews.values().iterator();
        while (entries.hasNext()) {
            Entry entry = entries.next();
            if (!entry.expiresAt().isAfter(now)) {
                retainedBytes -= entry.bytes();
                entries.remove();
            }
        }
    }

    private record Key(UUID scanId, UUID userId, Set<Selection> selection, String fingerprint) {}
    private record Entry(BatchPatchResponse preview, Instant expiresAt, long bytes) {}
}
