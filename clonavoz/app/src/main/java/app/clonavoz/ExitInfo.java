package app.clonavoz;

import android.app.*;
import android.content.Context;
import android.os.Build;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** Explica por que o Android fechou o app no meio de um trabalho. */
final class ExitInfo {
    static String explain(Context c, File marker) {
        String stage = "";
        try { stage = new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8); } catch (Exception ignored) { }
        int code = 0, signal = 0;
        if (Build.VERSION.SDK_INT >= 30) {
            List<ApplicationExitInfo> l = c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 1);
            if (!l.isEmpty()) { code = l.get(0).getReason(); signal = l.get(0).getStatus(); }
        }
        String why;
        if (code == 3 || (code == 2 && signal == 9)) why = "Faltou memória, e o Android fechou o app. Feche outros apps e tente de novo.";
        else if (code == 4 || code == 5 || code == 2) why = "O app teve uma falha interna.";
        else if (code == 10 || code == 11) why = "O app foi fechado antes de terminar.";
        else why = "O trabalho foi interrompido antes de terminar.";
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        c.getSystemService(ActivityManager.class).getMemoryInfo(m);
        return why + " Detalhes: " + (stage.isEmpty() ? "início" : stage) + ", código " + code + "/" + signal + ", " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE + ", " + Math.round(m.totalMem / 1e9) + " GB.";
    }
}
