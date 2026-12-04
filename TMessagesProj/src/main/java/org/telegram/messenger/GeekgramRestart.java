/*
 * Geekgram: 重启。
 *
 * hot()  —— 进程内重建界面栈：不退出应用、不重载账号数据，几百毫秒完成，
 *           用来把界面/主题/设置刷一遍。
 * cold() —— 结束进程再拉起来：账号数据导入之后必须走这条，
 *           因为原生层只在进程起来时读一次账号文件。
 */
package org.telegram.messenger;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Process;

import org.telegram.ui.LaunchActivity;

public final class GeekgramRestart {

    private GeekgramRestart() {
    }

    /** 有没有「导进来了但还没生效」的账号数据（这种必须完整重启） */
    public static boolean hasPendingAccountImport() {
        try {
            return GeekgramAccountImport.hasPending();
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * 热重启：只重建界面，进程不退出。
     *
     * @return false 表示这次不能热重启（有一份导入还没生效，或者启动界面拉不起来），
     *         调用方应该提示用户或改走 {@link #cold(Activity)}。
     */
    public static boolean hot(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        if (hasPendingAccountImport()) {
            return false;
        }
        try {
            Intent intent = new Intent(activity, LaunchActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            activity.startActivity(intent);
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            return false;
        }
    }

    /** 完整重启：先把界面收掉，稍后由系统拉起启动页，然后结束本进程。 */
    public static void cold(Activity activity) {
        if (activity == null) {
            return;
        }
        try {
            Context app = activity.getApplicationContext();
            Intent intent = new Intent(app, LaunchActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            int flags = PendingIntent.FLAG_CANCEL_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getActivity(app, 7711, intent, flags);
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                am.set(AlarmManager.RTC, System.currentTimeMillis() + 600, pi);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        try {
            activity.finishAffinity();
        } catch (Throwable ignore) {
        }
        Process.killProcess(Process.myPid());
    }
}
