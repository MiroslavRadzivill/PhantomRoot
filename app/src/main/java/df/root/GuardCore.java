package df.root;

/**
 * Pure-JVM state machine for BootGuard + Epoch Lease.
 * Kept free of Android dependencies so exhaustive BFS tests run directly on JVM.
 */
public final class GuardCore {
    public static final int MAX_CONSECUTIVE_FAILURES = 2;

    private GuardCore() {}

    public static String formatEpoch(
            String fingerprint,
            String securityPatch,
            String kernel,
            int versionCode
    ) {
        return safe(fingerprint) + "|" + safe(securityPatch) + "|" + safe(kernel) + "|v" + versionCode;
    }

    public static String epochDeltaSummary(String leasedEpoch, String currentEpoch) {
        String[] a = safe(leasedEpoch).split("\\|", -1);
        String[] b = safe(currentEpoch).split("\\|", -1);
        if (a.length < 4 || b.length < 4) {
            return "env changed";
        }
        StringBuilder sb = new StringBuilder();
        if (!a[1].equals(b[1])) appendPart(sb, "patch " + a[1] + " -> " + b[1]);
        if (!a[2].equals(b[2])) appendPart(sb, "kernel " + a[2] + " -> " + b[2]);
        if (!a[3].equals(b[3])) appendPart(sb, "app " + a[3] + " -> " + b[3]);
        if (!a[0].equals(b[0]) && sb.length() == 0) appendPart(sb, "build fingerprint changed");
        return sb.length() == 0 ? "unchanged" : sb.toString();
    }

    private static void appendPart(StringBuilder sb, String part) {
        if (sb.length() > 0) sb.append(", ");
        sb.append(part);
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    public static final class State {
        public final boolean pending;
        public final int pendingBoot;
        public final int lastFailedBoot;
        public final int lastAttemptBoot;
        public final int failCount;
        public final boolean paused;
        public final String leasedEpoch;
        public final boolean epochMismatch;

        public State(
                boolean pending,
                int pendingBoot,
                int lastFailedBoot,
                int lastAttemptBoot,
                int failCount,
                boolean paused,
                String leasedEpoch,
                boolean epochMismatch
        ) {
            this.pending = pending;
            this.pendingBoot = pendingBoot;
            this.lastFailedBoot = lastFailedBoot;
            this.lastAttemptBoot = lastAttemptBoot;
            this.failCount = Math.max(0, failCount);
            this.paused = paused;
            this.leasedEpoch = safe(leasedEpoch);
            this.epochMismatch = epochMismatch;
        }

        public static State initial() {
            return new State(false, -2, -2, -2, 0, false, "", false);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof State)) return false;
            State s = (State) o;
            return pending == s.pending
                    && pendingBoot == s.pendingBoot
                    && lastFailedBoot == s.lastFailedBoot
                    && lastAttemptBoot == s.lastAttemptBoot
                    && failCount == s.failCount
                    && paused == s.paused
                    && epochMismatch == s.epochMismatch
                    && leasedEpoch.equals(s.leasedEpoch);
        }

        @Override
        public int hashCode() {
            int h = pending ? 1 : 0;
            h = 31 * h + pendingBoot;
            h = 31 * h + lastFailedBoot;
            h = 31 * h + lastAttemptBoot;
            h = 31 * h + failCount;
            h = 31 * h + (paused ? 1 : 0);
            h = 31 * h + (epochMismatch ? 1 : 0);
            h = 31 * h + leasedEpoch.hashCode();
            return h;
        }

        @Override
        public String toString() {
            return "State{pending=" + pending
                    + ", pBoot=" + pendingBoot
                    + ", fBoot=" + lastFailedBoot
                    + ", aBoot=" + lastAttemptBoot
                    + ", fails=" + failCount
                    + ", paused=" + paused
                    + ", epochMismatch=" + epochMismatch
                    + ", epoch='" + leasedEpoch + "'}";
        }
    }

    public static final class Decision {
        public final boolean allow;
        public final boolean pauseNow;
        public final boolean epochMismatch;
        public final boolean accountedPreviousPending;
        public final String reason;
        public final State next;

        Decision(
                boolean allow,
                boolean pauseNow,
                boolean epochMismatch,
                boolean accountedPreviousPending,
                String reason,
                State next
        ) {
            this.allow = allow;
            this.pauseNow = pauseNow;
            this.epochMismatch = epochMismatch;
            this.accountedPreviousPending = accountedPreviousPending;
            this.reason = reason;
            this.next = next;
        }
    }

    /**
     * Reconcile observed /dev/df hook activity.
     * STRICT: no-op unless a boot run is actually pending.
     */
    public static State markObservedSuccessIfPending(State s) {
        if (!s.pending) {
            return s;
        }
        return new State(false, s.pendingBoot, s.lastFailedBoot, s.lastAttemptBoot, 0, false, s.leasedEpoch, false);
    }

    /**
     * Decide whether automatic boot execution may proceed for this broadcast.
     * - Deduplicates duplicate broadcasts within the same known BOOT_COUNT (>= 0).
     * - Rejects and pauses if the environment epoch changed (OTA / kernel / app version).
     * - Accounts for an unfinished previous pending run at most once.
     */
    public static Decision checkAndMarkStart(State s, int curBoot, String currentEpoch) {
        String curEpoch = safe(currentEpoch);

        // Already paused -> do not proceed until user explicitly resets / confirms epoch
        if (s.paused) {
            return new Decision(false, false, s.epochMismatch, false, "already_paused", s);
        }

        // Deduplicate multiple broadcasts within the same hardware boot count
        if (curBoot >= 0 && s.lastAttemptBoot == curBoot) {
            return new Decision(false, false, false, false, "duplicate_boot", s);
        }

        // Epoch Lease check: refuse blind autorun after OTA, kernel change, or app update
        if (!s.leasedEpoch.isEmpty() && !curEpoch.isEmpty() && !s.leasedEpoch.equals(curEpoch)) {
            State next = new State(
                    false,
                    s.pendingBoot,
                    s.lastFailedBoot,
                    curBoot >= 0 ? curBoot : s.lastAttemptBoot,
                    s.failCount,
                    true,
                    s.leasedEpoch,
                    true
            );
            return new Decision(false, true, true, false, "epoch_mismatch", next);
        }

        int fails = s.failCount;
        int lastFailed = s.lastFailedBoot;
        boolean accounted = false;

        if (s.pending) {
            if (s.pendingBoot >= 0) {
                if (s.pendingBoot != lastFailed) {
                    fails++;
                    lastFailed = s.pendingBoot;
                    accounted = true;
                }
            } else {
                // Unknown BOOT_COUNT (-1): count unfinished pending run once (it gets cleared below).
                fails++;
                lastFailed = -1;
                accounted = true;
            }
        }

        if (fails >= MAX_CONSECUTIVE_FAILURES) {
            State next = new State(
                    false,
                    s.pendingBoot,
                    lastFailed,
                    curBoot >= 0 ? curBoot : s.lastAttemptBoot,
                    fails,
                    true,
                    s.leasedEpoch,
                    false
            );
            return new Decision(false, true, false, accounted, "max_failures", next);
        }

        String leaseToKeep = s.leasedEpoch.isEmpty() ? curEpoch : s.leasedEpoch;
        State next = new State(
                true,
                curBoot,
                lastFailed,
                curBoot,
                fails,
                false,
                leaseToKeep,
                false
        );
        return new Decision(true, false, false, accounted, "allowed", next);
    }

    /**
     * Record the result of a boot run.
     * Idempotent when no run is pending (prevents double-counting on BOOT_COUNT == -1).
     */
    public static Decision markResult(State s, int curBoot, int rc, String currentEpoch) {
        String curEpoch = safe(currentEpoch);
        if (rc == 0) {
            String lease = curEpoch.isEmpty() ? s.leasedEpoch : curEpoch;
            State next = new State(false, s.pendingBoot, s.lastFailedBoot, s.lastAttemptBoot, 0, false, lease, false);
            return new Decision(true, false, false, false, "success", next);
        }

        // Ignore duplicate failure callback if pending was already cleared
        if (!s.pending) {
            return new Decision(false, false, s.epochMismatch, false, "ignored_not_pending", s);
        }

        int fails = s.failCount;
        int lastFailed = s.lastFailedBoot;
        if (curBoot >= 0) {
            if (lastFailed != curBoot) {
                fails++;
                lastFailed = curBoot;
            }
        } else {
            // pending transitions true -> false atomically, so this can count at most once per run
            fails++;
            lastFailed = -1;
        }
        boolean pauseNow = fails >= MAX_CONSECUTIVE_FAILURES;
        State next = new State(
                false,
                s.pendingBoot,
                lastFailed,
                s.lastAttemptBoot,
                fails,
                pauseNow,
                s.leasedEpoch,
                false
        );
        return new Decision(false, pauseNow, false, true, pauseNow ? "failed_paused" : "failed", next);
    }

    /** Explicitly reset failures/pause and re-sign the lease for the current environment. */
    public static State resetWithEpoch(String currentEpoch) {
        return new State(false, -2, -2, -2, 0, false, safe(currentEpoch), false);
    }

    /** Record a successful manual run: clears failure/pause and updates the lease if autorun is enabled. */
    public static State markManualSuccess(State s, String currentEpoch) {
        String curEpoch = safe(currentEpoch);
        String lease = curEpoch.isEmpty() ? s.leasedEpoch : curEpoch;
        return new State(false, -2, -2, -2, 0, false, lease, false);
    }

    /** Ensure a lease is recorded when enabling Start at Boot without silently wiping failure count. */
    public static State ensureEpochLease(State s, String currentEpoch) {
        if (!s.leasedEpoch.isEmpty()) {
            return s;
        }
        return new State(s.pending, s.pendingBoot, s.lastFailedBoot, s.lastAttemptBoot, s.failCount, s.paused, safe(currentEpoch), s.epochMismatch);
    }

    /**
     * Allow at most one retry on BOOT_COMPLETED in the same hardware boot when an earlier
     * LOCKED_BOOT_COMPLETED attempt returned cleanly with a non-zero exit code (not a crash/hang).
     */
    public static boolean canRetryAfterEarlyFailure(
            State s,
            int curBoot,
            boolean isBootCompleted,
            int lastRetriedBoot,
            String currentEpoch
    ) {
        if (!isBootCompleted || curBoot < 0) return false;
        if (s.paused || s.pending) return false;
        if (s.lastAttemptBoot != curBoot || s.lastFailedBoot != curBoot) return false;
        if (lastRetriedBoot == curBoot) return false;
        if (s.failCount <= 0 || s.failCount >= MAX_CONSECUTIVE_FAILURES) return false;
        String curEpoch = safe(currentEpoch);
        return s.leasedEpoch.isEmpty() || curEpoch.isEmpty() || s.leasedEpoch.equals(curEpoch);
    }

    /** Transition state to pending for the single BOOT_COMPLETED retry without altering failCount. */
    public static State markRetryStart(State s, int curBoot) {
        return new State(true, curBoot, s.lastFailedBoot, curBoot, s.failCount, false, s.leasedEpoch, false);
    }
}
