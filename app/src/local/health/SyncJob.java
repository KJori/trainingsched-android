package local.health;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/**
 * Background syncs, run by Android when there is a network:
 * - SOON: right after a photo is taken, on any network, retried with back-off while photos wait.
 * - ON_WIFI: the same, but waits for Wi-Fi, so a phone that comes home sends its photos then,
 *   rather than at the next back-off.
 * - PERIODIC: every few hours, so the plan stays fresh and nothing waits too long.
 * All survive a restart (persisted).
 */
public class SyncJob extends JobService {
    static final int SOON = 1, ON_WIFI = 2, PERIODIC = 3;
    static final long PERIOD_MS = 3 * 60 * 60 * 1000L;

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        ComponentName cn = new ComponentName(c, SyncJob.class);
        js.schedule(new JobInfo.Builder(SOON, cn)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
                .build());
        js.schedule(new JobInfo.Builder(ON_WIFI, cn)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPersisted(true)
                .build());
        schedulePeriodic(c);
    }

    static void schedulePeriodic(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null || js.getPendingJob(PERIODIC) != null) return;
        js.schedule(new JobInfo.Builder(PERIODIC, new ComponentName(c, SyncJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIOD_MS)
                .setPersisted(true)
                .build());
    }

    static void cancelAll(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js != null) js.cancelAll();
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Net.background.execute(() -> {
            Sync.Result r = Sync.run(this);
            boolean again = params.getJobId() != PERIODIC && r.retry();
            if (!again && r.left == 0) {
                JobScheduler js = getSystemService(JobScheduler.class);
                if (js != null) js.cancel(params.getJobId() == SOON ? ON_WIFI : SOON);
            }
            jobFinished(params, again);
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // stopped by the system (network gone): try again later
    }
}
