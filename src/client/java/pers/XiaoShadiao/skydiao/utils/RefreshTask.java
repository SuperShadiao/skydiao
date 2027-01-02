package pers.XiaoShadiao.skydiao.utils;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** 在客户端线程读取开关，按上一次后台刷新结束的时间限频。 */
public final class RefreshTask {
    private final Executor executor;
    private final BooleanSupplier enabled;
    private final LongSupplier refresh;
    private volatile long nextRun;
    private volatile boolean requested;

    private RefreshTask(Executor executor, BooleanSupplier enabled, LongSupplier refresh) {
        this.executor = executor;
        this.enabled = enabled;
        this.refresh = refresh;
    }

    /** 刷新函数返回下次尝试前的等待毫秒数，可按成功或失败设置不同间隔。 */
    public static void register(Executor executor, BooleanSupplier enabled, LongSupplier refresh) {
        RefreshTask task = new RefreshTask(executor, enabled, refresh);
        ClientTickEvents.END_CLIENT_TICK.register(client -> task.tick());
    }

    private void tick() {
        long due = nextRun;
        if (due == Long.MAX_VALUE) {
            // 同一个执行器上可能还有别的请求，排队期间关闭就跳过本次刷新。
            if (requested && !enabled.getAsBoolean()) requested = false;
            return;
        }
        if (System.currentTimeMillis() < due || !enabled.getAsBoolean()) return;
        requested = true;
        nextRun = Long.MAX_VALUE;
        executor.execute(() -> {
            long delay = 60_000L;
            try {
                if (requested) delay = refresh.getAsLong();
                else delay = 0L;
            } finally {
                nextRun = System.currentTimeMillis() + delay;
            }
        });
    }
}
