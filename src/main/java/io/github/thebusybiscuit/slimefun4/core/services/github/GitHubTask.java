package io.github.thebusybiscuit.slimefun4.core.services.github;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bukkit.Bukkit;

import io.github.bakedlibs.dough.skins.CustomGameProfile;
import io.github.bakedlibs.dough.skins.PlayerSkin;
import io.github.bakedlibs.dough.skins.UUIDLookup;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;

/**
 * This {@link GitHubTask} represents a {@link Runnable} that is run every X minutes.
 * It retrieves every {@link Contributor} of this project from GitHub.
 *
 * @author TheBusyBiscuit
 *
 * @see GitHubService
 * @see Contributor
 *
 */
class GitHubTask implements Runnable {

    private static final int MAX_REQUESTS_PER_MINUTE = 16;
    private final GitHubService gitHubService;
    private boolean retryScheduled;
    private long nextSkinBatch;
    private long backoffTicks = 5 * 60 * 20L;
    private static final long MAX_BACKOFF_TICKS = 60 * 60 * 20L;

    GitHubTask(@Nonnull GitHubService github) {
        gitHubService = github;
    }

    @Override
    public void run() {

        if (Bukkit.isPrimaryThread()) {
            Slimefun.logger().log(Level.SEVERE, "The contributors task may never run on the main Thread!");
            return;
        }

        connectAndCache();
        grabTextures();
    }

    private void connectAndCache() {
        gitHubService.getConnectors().forEach(GitHubConnector::download);
    }

    /**
     * This method will pull the skin textures for every {@link Contributor} and store
     * the {@link UUID} and received skin inside a local cache {@link File}.
     */
    private synchronized void grabTextures() {
        // Cached contributor heads are still loaded by Contributor/GitHubService.
        // Cosmetic HTTP lookups are opt-in and never required for gameplay.
        if (!Slimefun.instance().getConfig().getBoolean("options.fetch-contributor-skins", false)) {
            return;
        }
        long remaining = nextSkinBatch - System.currentTimeMillis();
        if (remaining > 0) {
            scheduleSkinBatch((remaining + 49) / 50);
            return;
        }

        /**
         * Store all queried usernames to prevent 429 responses for pinging
         * the same URL twice in one run.
         */
        Map<String, String> skins = new HashMap<>();
        int requests = 0;

        for (Contributor contributor : gitHubService.getContributors().values()) {
            int newRequests = requestTexture(contributor, skins);
            requests += newRequests;

            if (newRequests < 0 || requests >= MAX_REQUESTS_PER_MINUTE) {
                break;
            }
        }

        if (requests >= MAX_REQUESTS_PER_MINUTE
                && Slimefun.instance() != null
                && Slimefun.instance().isEnabled()) {
            // Slow down API requests and wait a minute after more than x requests were made
            nextSkinBatch = System.currentTimeMillis() + 120_000;
            scheduleSkinBatch(2 * 60 * 20L);
        }

        for (GitHubConnector connector : gitHubService.getConnectors()) {
            if (connector instanceof ContributionsConnector contributionsConnector
                    && !contributionsConnector.hasFinished()) {
                return;
            }
        }

        /**
         * We only wanna save this if all Connectors finished already.
         * This will run multiple times but thats okay, this way we get as much
         * data as possible stored.
         */
        gitHubService.saveCache();
    }

    private int requestTexture(@Nonnull Contributor contributor, @Nonnull Map<String, String> skins) {
        if (!contributor.hasTexture()) {
            String cached = gitHubService.getCachedTexture(contributor.getName());
            if (cached != null && !cached.isEmpty()) {
                contributor.setTexture(cached);
                return 0;
            }
            try {
                if (skins.containsKey(contributor.getMinecraftName())) {
                    contributor.setTexture(skins.get(contributor.getMinecraftName()));
                } else {
                    boolean hadUuid = contributor.getUniqueId().isPresent();
                    contributor.setTexture(pullTexture(contributor, skins));
                    backoffTicks = 5 * 60 * 20L;
                    return hadUuid ? 1 : 2;
                }
            } catch (IllegalArgumentException x) {
                // There cannot be a texture found because it is not a valid MC username
                contributor.setTexture(null);
            } catch (InterruptedException x) {
                Slimefun.logger().log(Level.WARNING, "The contributors thread was interrupted!");
                Thread.currentThread().interrupt();
                return -1;
            } catch (Exception x) {
                long delay = backoffTicks;
                nextSkinBatch = System.currentTimeMillis() + delay * 50;
                backoffTicks = Math.min(backoffTicks * 2, MAX_BACKOFF_TICKS);
                Slimefun.logger().log(Level.WARNING,
                        "Contributor skin lookup failed ({0}); pausing skin requests for {1} seconds. "
                                + "Cached heads and gameplay remain available. "
                                + "Set options.fetch-contributor-skins to false to disable cosmetic lookups.",
                        new Object[] {x.getMessage(), delay / 20});
                scheduleSkinBatch(delay);

                return -1;
            }
        }

        return 0;
    }

    /** One pending continuation per task, including when the hourly refresh overlaps a retry. */
    private void scheduleSkinBatch(long delayTicks) {
        if (retryScheduled || Slimefun.instance() == null || !Slimefun.instance().isEnabled()) return;
        retryScheduled = true;
        try {
            Bukkit.getScheduler().runTaskLaterAsynchronously(Slimefun.instance(), () -> {
                synchronized (GitHubTask.this) {
                    retryScheduled = false;
                    grabTextures();
                }
            }, Math.max(1, delayTicks));
        } catch (RuntimeException e) {
            retryScheduled = false;
            throw e;
        }
    }

    private @Nullable String pullTexture(@Nonnull Contributor contributor, @Nonnull Map<String, String> skins)
            throws InterruptedException, ExecutionException, TimeoutException {
        Optional<UUID> uuid = contributor.getUniqueId();

        if (!uuid.isPresent()) {
            CompletableFuture<UUID> future =
                    UUIDLookup.getUuidFromUsername(Slimefun.instance(), contributor.getMinecraftName());

            // Fixes #3241 - Do not wait for more than 30 seconds
            uuid = Optional.ofNullable(future.get(30, TimeUnit.SECONDS));
            uuid.ifPresent(contributor::setUniqueId);
        }

        if (uuid.isPresent()) {
            CompletableFuture<PlayerSkin> future = PlayerSkin.fromPlayerUUID(Slimefun.instance(), uuid.get());
            // fix: # 1128 1.21.9 compatibility
            Optional<String> skin =
                    Optional.of(CustomGameProfile.getBase64Texture(future.get(30, TimeUnit.SECONDS).getProfile()));
            skins.put(contributor.getMinecraftName(), skin.orElse(""));
            return skin.orElse(null);
        } else {
            return null;
        }
    }
}
