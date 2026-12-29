import df.root.GuardCore;
import df.root.GuardCore.Decision;
import df.root.GuardCore.State;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;

/**
 * Pure-JVM exhaustive BFS verifier for GuardCore invariants.
 * Run with: javac ... && java GuardCoreTest
 */
public class GuardCoreTest {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) {
            throw new AssertionError("FAILED: " + msg);
        }
    }

    public static void main(String[] args) {
        testObservedSuccessDoesNotWipeNonPendingFailure();
        testEpochMismatchBlocksAutorunAndReportsDelta();
        testDuplicateBroadcastSameBootCountIgnored();
        testUnknownBootCountNoDoubleFailureOnRepeatedMarkResult();
        testTwoRealFailuresPauseAutorun();
        testEnsureEpochLeaseDoesNotWipeFailCount();
        testManualSuccessReSignsEpochAndClearsPause();
        testBootCompletedSingleRetryAfterEarlyFailure();
        testExhaustiveBfsInvariants();
        System.out.println("GuardCoreTest: ALL " + checks + " assertions PASSED");
    }

    private static void testObservedSuccessDoesNotWipeNonPendingFailure() {
        String e1 = GuardCore.formatEpoch("fp1", "2026-12-01", "6.1.99", 10);
        State s = State.initial();
        Decision start = GuardCore.checkAndMarkStart(s, 1, e1);
        check(start.allow, "boot 1 should start");
        Decision fail = GuardCore.markResult(start.next, 1, -1, e1);
        check(fail.next.failCount == 1 && !fail.next.pending && !fail.next.paused, "fail 1 recorded");

        // Bug #1 regression: observing /dev/df when pending==false must NOT wipe failCount
        State afterObserve = GuardCore.markObservedSuccessIfPending(fail.next);
        check(afterObserve.failCount == 1, "failCount preserved when pending==false");
        check(!afterObserve.paused, "paused unchanged");

        // Also paused state must remain paused
        State paused = new State(false, 2, 2, 2, 2, true, e1, false);
        check(GuardCore.markObservedSuccessIfPending(paused).paused, "paused preserved when pending==false");
    }

    private static void testEpochMismatchBlocksAutorunAndReportsDelta() {
        String e1 = GuardCore.formatEpoch("fp1", "2026-12-01", "6.1.99", 10);
        String e2 = GuardCore.formatEpoch("fp2", "2027-01-01", "6.1.99", 10);
        State s = GuardCore.resetWithEpoch(e1);
        Decision d = GuardCore.checkAndMarkStart(s, 5, e2);
        check(!d.allow, "OTA epoch mismatch must block autorun");
        check(d.pauseNow && d.epochMismatch, "OTA epoch mismatch must pause with flag");
        check(d.next.paused && d.next.epochMismatch, "next state keeps epochMismatch");
        String delta = GuardCore.epochDeltaSummary(e1, e2);
        check(delta.contains("2026-12-01 -> 2027-01-01"), "delta mentions patch change: " + delta);
    }

    private static void testDuplicateBroadcastSameBootCountIgnored() {
        String e1 = GuardCore.formatEpoch("fp1", "2026-12-01", "6.1.99", 10);
        State s = GuardCore.resetWithEpoch(e1);
        Decision first = GuardCore.checkAndMarkStart(s, 10, e1);
        check(first.allow, "first broadcast allowed");
        Decision second = GuardCore.checkAndMarkStart(first.next, 10, e1);
        check(!second.allow && "duplicate_boot".equals(second.reason), "duplicate broadcast blocked");
        check(second.next.failCount == 0, "duplicate broadcast must not increment failCount");
    }

    private static void testUnknownBootCountNoDoubleFailureOnRepeatedMarkResult() {
        String e1 = GuardCore.formatEpoch("fp1", "2026-12-01", "6.1.99", 10);
        State s = GuardCore.resetWithEpoch(e1);
        Decision start = GuardCore.checkAndMarkStart(s, -1, e1);
        check(start.allow && start.next.pending, "start allowed with BOOT_COUNT=-1");

        Decision fail1 = GuardCore.markResult(start.next, -1, -1, e1);
        check(fail1.next.failCount == 1 && !fail1.next.paused, "first failure counts once");

        // Bug #2 regression: repeated markResult(-1) when pending==false must NOT double-count
        Decision failDup = GuardCore.markResult(fail1.next, -1, -1, e1);
        check(failDup.next.failCount == 1 && !failDup.next.paused, "duplicate failure ignored");
        check("ignored_not_pending".equals(failDup.reason), "reason is ignored_not_pending");
    }

    private static void testTwoRealFailuresPauseAutorun() {
        String e1 = GuardCore.formatEpoch("fp1", "2026-12-01", "6.1.99", 10);
        State s = GuardCore.resetWithEpoch(e1);
        Decision b1 = GuardCore.checkAndMarkStart(s, 1, e1);
        // Simulate crash before markResult
        Decision b2 = GuardCore.checkAndMarkStart(b1.next, 2, e1);
        check(b2.allow && b2.next.failCount == 1 && b2.accountedPreviousPending, "boot 2 counts boot 1 crash");
        // Simulate crash before markResult again
        Decision b3 = GuardCore.checkAndMarkStart(b2.next, 3, e1);
        check(!b3.allow && b3.pauseNow && b3.next.paused, "boot 3 pauses after 2 consecutive unfinished boots");
    }

    private static void testEnsureEpochLeaseDoesNotWipeFailCount() {
        String e1 = GuardCore.formatEpoch("fp1", "2026-12-01", "6.1.99", 10);
        State s = new State(false, 1, 1, 1, 1, false, "", false);
        State leased = GuardCore.ensureEpochLease(s, e1);
        check(leased.failCount == 1, "ensureEpochLease preserves failCount");
        check(e1.equals(leased.leasedEpoch), "ensureEpochLease sets epoch");
    }

    private static void testManualSuccessReSignsEpochAndClearsPause() {
        String e1 = GuardCore.formatEpoch("fp1", "2026-12-01", "6.1.99", 10);
        String e2 = GuardCore.formatEpoch("fp2", "2027-01-01", "6.1.99", 11);
        State paused = GuardCore.checkAndMarkStart(GuardCore.resetWithEpoch(e1), 1, e2).next;
        check(paused.paused && paused.epochMismatch, "paused due to mismatch");
        State afterManual = GuardCore.markManualSuccess(paused, e2);
        check(!afterManual.paused && !afterManual.epochMismatch && afterManual.failCount == 0, "manual ok clears pause");
        check(e2.equals(afterManual.leasedEpoch), "manual ok re-signs epoch");
    }

    private static void testBootCompletedSingleRetryAfterEarlyFailure() {
        String e1 = GuardCore.formatEpoch("fp1", "2026-12-01", "6.12.30", 4075);
        String e2 = GuardCore.formatEpoch("fp2", "2027-01-01", "6.12.30", 4075);
        State s = GuardCore.resetWithEpoch(e1);
        Decision start = GuardCore.checkAndMarkStart(s, 582, e1);
        check(start.allow, "early boot starts");
        check(!GuardCore.canRetryAfterEarlyFailure(start.next, 582, true, -2, e1), "no retry while still pending");

        Decision earlyFail = GuardCore.markResult(start.next, 582, 3, e1);
        check(earlyFail.next.failCount == 1 && !earlyFail.next.pending && !earlyFail.next.paused, "early rc=3 recorded once");
        check(!GuardCore.canRetryAfterEarlyFailure(earlyFail.next, 582, false, -2, e1), "no retry on non-BOOT_COMPLETED");
        check(!GuardCore.canRetryAfterEarlyFailure(earlyFail.next, 582, true, 582, e1), "no second retry in same boot");
        check(!GuardCore.canRetryAfterEarlyFailure(earlyFail.next, 582, true, -2, e2), "no retry on epoch mismatch");
        check(GuardCore.canRetryAfterEarlyFailure(earlyFail.next, 582, true, -2, e1), "single retry allowed on BOOT_COMPLETED");

        State retryStart = GuardCore.markRetryStart(earlyFail.next, 582);
        check(retryStart.pending && retryStart.failCount == 1, "retry marks pending without changing failCount");

        Decision retryFail = GuardCore.markResult(retryStart, 582, 3, e1);
        check(retryFail.next.failCount == 1 && !retryFail.next.paused, "retry failure does not double-count same boot");

        Decision retryOk = GuardCore.markResult(retryStart, 582, 0, e1);
        check(retryOk.next.failCount == 0 && !retryOk.next.pending && !retryOk.next.paused, "retry success resets state");

        State paused = new State(false, 582, 582, 582, 2, true, e1, false);
        check(!GuardCore.canRetryAfterEarlyFailure(paused, 582, true, -2, e1), "paused state never retries");
    }

    private static void testExhaustiveBfsInvariants() {
        String e1 = "fp1|2026-12|6.1|v1";
        String e2 = "fp2|2027-01|6.1|v1";
        String[] epochs = new String[]{e1, e2};
        int[] boots = new int[]{-1, 1, 2, 3};

        State start = GuardCore.resetWithEpoch(e1);
        Set<State> visited = new HashSet<>();
        Queue<State> q = new ArrayDeque<>();
        visited.add(start);
        q.add(start);

        int maxStates = 12_000;
        while (!q.isEmpty() && visited.size() < maxStates) {
            State cur = q.poll();
            check(cur.failCount >= 0 && cur.failCount <= GuardCore.MAX_CONSECUTIVE_FAILURES,
                    "failCount bounded: " + cur);
            if (cur.paused) {
                check(!cur.pending, "paused state must never remain pending: " + cur);
            }

            // Transition 1: markObservedSuccessIfPending
            State obs = GuardCore.markObservedSuccessIfPending(cur);
            if (!cur.pending) {
                check(obs.equals(cur), "observe without pending must be no-op: " + cur);
            }
            if (visited.add(obs)) q.add(obs);

            // Transition 2: checkAndMarkStart for each boot/epoch
            for (String ep : epochs) {
                for (int boot : boots) {
                    Decision d = GuardCore.checkAndMarkStart(cur, boot, ep);
                    if (cur.paused) {
                        check(!d.allow, "paused state must never allow autorun: " + cur);
                    }
                    if (!cur.leasedEpoch.isEmpty() && !cur.leasedEpoch.equals(ep)) {
                        check(!d.allow, "epoch mismatch must never allow autorun: " + cur + " vs " + ep);
                    }
                    if (cur.pending && boot >= 0 && cur.lastAttemptBoot == boot) {
                        check(!d.allow, "duplicate boot must never allow autorun: " + cur);
                    }
                    if (visited.add(d.next)) q.add(d.next);
                }

                // Transition 3: markResult (success and failure)
                for (int boot : boots) {
                    Decision ok = GuardCore.markResult(cur, boot, 0, ep);
                    check(!ok.next.pending && ok.next.failCount == 0 && !ok.next.paused, "rc=0 clears state");
                    if (visited.add(ok.next)) q.add(ok.next);

                    Decision fl = GuardCore.markResult(cur, boot, -1, ep);
                    if (!cur.pending) {
                        check(fl.next.failCount == cur.failCount, "non-pending failure must not bump failCount");
                    }
                    if (visited.add(fl.next)) q.add(fl.next);
                }

                // Transition 4: manual success
                State man = GuardCore.markManualSuccess(cur, ep);
                if (visited.add(man)) q.add(man);
            }
        }
        check(visited.size() > 50, "BFS explored non-trivial state space: " + visited.size());
    }
}
