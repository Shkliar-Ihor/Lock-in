package io.github.shkliarihor.lockin;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Кнопки в сповіщеннях, які спрацьовують без відкриття Lock-in.
 * Дія записується в CapacitorStorage (ключ lockin.bg), а застосунок
 * застосовує її при наступному відкритті чи поверненні.
 */
public class BgActionReceiver extends BroadcastReceiver {
    static final String PREFS = "CapacitorStorage";
    static final String K_ID = "LocalNotificationId";
    static final String K_ACT = "LocalNotificationUserAction";
    static final String K_OBJ = "LocalNotficationObject";
    static final String REPOST = "lockin.REPOST";

    @Override
    public void onReceive(Context c, Intent i) {
        int id = i.getIntExtra(K_ID, Integer.MIN_VALUE);
        String act = i.getStringExtra(K_ACT);
        String src = i.getStringExtra(K_OBJ);
        if (id == Integer.MIN_VALUE || src == null) return;
        String task = null;
        try {
            JSONObject x = new JSONObject(src).optJSONObject("extra");
            if (x != null) task = x.optString("task", null);
        } catch (Exception e) { }

        if (REPOST.equals(i.getAction())) {
            if (task == null || isClosed(c, task)) return;
            post(c, id, src);
            return;
        }
        NotificationManagerCompat.from(c).cancel(id);
        if (act == null || task == null) return;
        long now = System.currentTimeMillis();
        record(c, task, act, now);
        if ("bg_snooze".equals(act)) schedule(c, id, src, now + 30 * 60 * 1000L);
    }

    static boolean isClosed(Context c, String task) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            JSONArray closed = new JSONArray(p.getString("lockin.closed", "[]"));
            for (int k = 0; k < closed.length(); k++) if (task.equals(closed.optString(k))) return true;
            JSONArray bg = new JSONArray(p.getString("lockin.bg", "[]"));
            for (int k = 0; k < bg.length(); k++) {
                JSONObject o = bg.optJSONObject(k);
                if (o != null && task.equals(o.optString("task")) && "bg_done".equals(o.optString("a"))) return true;
            }
        } catch (Exception e) { }
        return false;
    }

    static synchronized void record(Context c, String task, String act, long t) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            JSONArray a = new JSONArray(p.getString("lockin.bg", "[]"));
            JSONObject o = new JSONObject();
            o.put("task", task);
            o.put("a", act);
            o.put("t", t);
            a.put(o);
            p.edit().putString("lockin.bg", a.toString()).commit();
        } catch (Exception e) { }
    }

    static int piFlags() {
        int f = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) f |= PendingIntent.FLAG_IMMUTABLE;
        return f;
    }

    static Intent self(Context c, int id, String src, String act) {
        Intent i = new Intent(c, BgActionReceiver.class);
        i.putExtra(K_ID, id);
        i.putExtra(K_OBJ, src);
        if (act != null) i.putExtra(K_ACT, act);
        return i;
    }

    static void schedule(Context c, int id, String src, long at) {
        Intent i = self(c, id, src, null);
        i.setAction(REPOST);
        PendingIntent pi = PendingIntent.getBroadcast(c, id * 10 + 7, i, piFlags());
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        try {
            if (exact && Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else if (exact) am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
            else if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.set(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.set(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    static void post(Context c, int id, String src) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            JSONObject n = new JSONObject(src);
            String ch = n.optString("channelId", "default");
            int icon = c.getResources().getIdentifier("ic_stat_lockin", "drawable", c.getPackageName());
            Intent open = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
            if (open == null) return;
            open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            open.putExtra(K_ID, id);
            open.putExtra(K_ACT, "tap");
            open.putExtra(K_OBJ, src);
            int f = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) f |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent tap = PendingIntent.getActivity(c, id * 10 + 1, open, f);
            Intent d = self(c, id, src, "bg_done"); d.setAction("lockin.ACTION.done");
            Intent s = self(c, id, src, "bg_snooze"); s.setAction("lockin.ACTION.snooze");
            NotificationCompat.Builder b = new NotificationCompat.Builder(c, ch)
                .setSmallIcon(icon != 0 ? icon : android.R.drawable.ic_dialog_info)
                .setContentTitle(n.optString("title", "Lock-in"))
                .setContentText(n.optString("body", ""))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(n.optString("body", "")))
                .setColor(0xFFE5262B)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(tap)
                .addAction(0, "✓ Виконано", PendingIntent.getBroadcast(c, id * 10 + 2, d, piFlags()))
                .addAction(0, "⏰ Через 30 хв", PendingIntent.getBroadcast(c, id * 10 + 3, s, piFlags()));
            NotificationManagerCompat.from(c).notify(id, b.build());
        } catch (SecurityException e) {
        } catch (Exception e) { }
    }
}
