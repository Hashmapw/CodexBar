package com.codexbar.android;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class QuotaJob extends JobService {
    private static final int PERIODIC = 230, MANUAL = 231;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    static void schedule(Context ctx) {
        if (new QuotaStore(ctx).endpoint().isEmpty()) return;
        JobScheduler jobs = ctx.getSystemService(JobScheduler.class);
        if (jobs.getPendingJob(PERIODIC) == null) {
            jobs.schedule(new JobInfo.Builder(PERIODIC, new ComponentName(ctx, QuotaJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                    .setPeriodic(15 * 60_000L).build());
        }
    }

    static void request(Context ctx) {
        if (new QuotaStore(ctx).endpoint().isEmpty()) return;
        JobScheduler jobs = ctx.getSystemService(JobScheduler.class);
        if (jobs.getPendingJob(MANUAL) == null) {
            jobs.schedule(new JobInfo.Builder(MANUAL, new ComponentName(ctx, QuotaJob.class))
                    .setOverrideDeadline(0).build());
        }
    }

    static void fetch(Context ctx, Runnable finished) {
        Context app = ctx.getApplicationContext();
        IO.execute(() -> {
            try { new QuotaStore(app).refresh(); }
            finally {
                new Handler(Looper.getMainLooper()).post(() -> {
                    QuotaWidget.render(app);
                    finished.run();
                });
            }
        });
    }

    @Override public boolean onStartJob(JobParameters params) {
        fetch(this, () -> jobFinished(params, false));
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) { return false; }
}
