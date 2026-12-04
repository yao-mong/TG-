/*
 * Geekgram - 每日 8:00 心跳的闹钟接收器
 * 到点上报一次，然后把第二天的闹钟排上。
 */
package org.telegram.messenger;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class GeekgramHeartbeatReceiver extends BroadcastReceiver {

    public static final String ACTION_HEARTBEAT = "org.telegram.geekgram.HEARTBEAT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) {
            return;
        }
        final PendingResult result = goAsync();
        final Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
        new Thread(() -> {
            try {
                GeekgramHeartbeat.sendSync(app);
            } catch (Throwable ignore) {
            } finally {
                try {
                    GeekgramHeartbeat.schedule(app);
                } catch (Throwable ignore) {
                }
                try {
                    result.finish();
                } catch (Throwable ignore) {
                }
            }
        }, "geekgram-heartbeat-alarm").start();
    }
}
