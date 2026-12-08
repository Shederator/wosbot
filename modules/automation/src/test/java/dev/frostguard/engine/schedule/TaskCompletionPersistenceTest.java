package dev.frostguard.engine.schedule;

import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.runtime.WorkspacePaths;
import dev.frostguard.api.runtime.WorkspaceSession;
import dev.frostguard.data.entity.DailyTask;
import dev.frostguard.data.repository.DailyTaskRepository;
import dev.frostguard.engine.error.TaskPreemptedException;
import dev.frostguard.engine.service.ProfileService;
import dev.frostguard.engine.service.ScheduleService;
import dev.frostguard.engine.service.TaskFailureIncidentService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskCompletionPersistenceTest {

    private static final LocalDateTime PRIOR_COMPLETION = LocalDateTime.of(2025, 1, 1, 12, 0);

    @BeforeAll
    static void initializeTestWorkspace() {
        WorkspaceSession.initializeLayout(WorkspacePaths.current());
    }

    @Test
    void successUpdatesPreviousCompletionAndNextSchedule() {
        AccountDescriptor profile = createTestProfile();
        LocalDateTime nextScheduled = LocalDateTime.now().plusHours(4).truncatedTo(ChronoUnit.SECONDS);
        initTaskRecord(profile, TpDailyTaskEnum.HERO_RECRUITMENT);

        RecordingQueue queue = new RecordingQueue(profile);
        queue.enqueue(new SuccessfulTask(profile, TpDailyTaskEnum.HERO_RECRUITMENT, nextScheduled));
        queue.runSchedulerTick();

        DailyTask persisted = DailyTaskRepository.getRepository()
                .findByAccountIdAndTaskType(profile.getId(), TpDailyTaskEnum.HERO_RECRUITMENT);
        assertNotNull(persisted.getPreviousRun());
        assertCloseTo(LocalDateTime.now(), persisted.getPreviousRun());
        assertCloseTo(nextScheduled, persisted.getNextRunAt());
    }

    @Test
    void unhandledFailurePreservesPreviousCompletionAndPersistsBoundedRetry() {
        AccountDescriptor profile = createTestProfile();
        initTaskRecord(profile, TpDailyTaskEnum.ARENA);

        RecordingQueue queue = new RecordingQueue(profile);
        queue.enqueue(new FailingTask(profile, TpDailyTaskEnum.ARENA));
        queue.runSchedulerTick();

        DailyTask persisted = DailyTaskRepository.getRepository()
                .findByAccountIdAndTaskType(profile.getId(), TpDailyTaskEnum.ARENA);
        assertEquals(PRIOR_COMPLETION, persisted.getPreviousRun(),
                "an unhandled failure must not record a completion");
        assertCloseTo(LocalDateTime.now().plus(TaskFailureIncidentService.DEFAULT_UNHANDLED_RETRY_DELAY),
                persisted.getNextRunAt());
    }

    @Test
    void preemptionPreservesPreviousCompletionAndPersistsImmediateRetry() {
        AccountDescriptor profile = createTestProfile();
        initTaskRecord(profile, TpDailyTaskEnum.INTEL);

        RecordingQueue queue = new RecordingQueue(profile);
        queue.enqueue(new PreemptedTask(profile, TpDailyTaskEnum.INTEL));
        queue.runSchedulerTick();

        DailyTask persisted = DailyTaskRepository.getRepository()
                .findByAccountIdAndTaskType(profile.getId(), TpDailyTaskEnum.INTEL);
        assertEquals(PRIOR_COMPLETION, persisted.getPreviousRun(),
                "a preempted run must not record a completion");
        assertCloseTo(LocalDateTime.now(), persisted.getNextRunAt());
    }

    private static AccountDescriptor createTestProfile() {
        AccountDescriptor profile = new AccountDescriptor(
                null, "Persistence test " + UUID.randomUUID(), "0", false, 100L, 30L);
        ProfileService.obtain().createAccount(profile);
        return profile;
    }

    private static void initTaskRecord(AccountDescriptor profile, TpDailyTaskEnum taskType) {
        DailyTaskRepository repository = DailyTaskRepository.getRepository();
        ScheduleService.obtain().persistDailyCompletion(profile, taskType, LocalDateTime.now());
        DailyTask record = repository.findByAccountIdAndTaskType(profile.getId(), taskType);
        record.setPreviousRun(PRIOR_COMPLETION);
        repository.saveDailyTask(record);
    }

    private static void assertCloseTo(LocalDateTime expected, LocalDateTime actual) {
        assertTrue(Duration.between(expected, actual).abs().compareTo(Duration.ofSeconds(2)) < 0,
                () -> "expected " + expected + " but was " + actual);
    }

    private static final class SuccessfulTask extends DelayedTask {
        private final LocalDateTime nextSchedule;

        private SuccessfulTask(AccountDescriptor profile, TpDailyTaskEnum tpTask, LocalDateTime nextSchedule) {
            super(profile, tpTask);
            this.nextSchedule = nextSchedule;
        }

        @Override
        public void run() {
            setRecurring(true);
            reschedule(nextSchedule);
        }

        @Override
        protected void execute() {
        }
    }

    private static final class FailingTask extends DelayedTask {
        private FailingTask(AccountDescriptor profile, TpDailyTaskEnum tpTask) {
            super(profile, tpTask);
        }

        @Override
        public void run() {
            throw new RuntimeException("Transient connection timeout");
        }

        @Override
        protected void execute() {
        }
    }

    private static final class PreemptedTask extends DelayedTask {
        private PreemptedTask(AccountDescriptor profile, TpDailyTaskEnum tpTask) {
            super(profile, tpTask);
        }

        @Override
        public void run() {
            throw new TaskPreemptedException("Bear Trap rally joined");
        }

        @Override
        protected void execute() {
        }
    }

    private static final class RecordingQueue extends TaskQueue {
        private RecordingQueue(AccountDescriptor profile) {
            super(profile);
        }

        @Override
        protected void acquireSlot() {
            markSlotAcquired();
        }

        @Override
        protected boolean stopBlockedGameProcess(DelayedTask task) {
            return true;
        }

        @Override
        protected void releaseEmulatorSlotLease() {
        }

        @Override
        protected void handleIdleTransitions() {
        }

        @Override
        protected void sleepSchedulerTick(long millis) {
        }

        @Override
        protected void sleepPausedTick() {
        }
    }
}
