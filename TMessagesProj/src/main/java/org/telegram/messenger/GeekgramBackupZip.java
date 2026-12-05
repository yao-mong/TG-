/*
 * Geekgram - 账号备份打包 / 解包
 *
 * 把本机账号数据（tgnet.dat / dcNconf.dat / userconfig*.xml）打成一个 zip，
 * 也可以把 zip 解回去（走 GeekgramAccountImport 的暂存 + 重启落盘流程）。
 *
 * 导出页、云端备份页共用这一份逻辑。
 */
package org.telegram.messenger;

import android.text.TextUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class GeekgramBackupZip {

    public static class Item {
        public final File file;
        public final String entryName;
        public final String label;

        Item(File file, String entryName, String label) {
            this.file = file;
            this.entryName = entryName;
            this.label = label;
        }
    }

    // ------------------------------------------------------------ 收集

    public static ArrayList<Item> collect() {
        ArrayList<Item> out = new ArrayList<>();
        File filesDir = ApplicationLoader.getFilesDirFixed();
        collectDir(filesDir, null, out);

        File[] subs = filesDir.listFiles();
        if (subs != null) {
            Arrays.sort(subs, Comparator.comparing(File::getName));
            for (File sub : subs) {
                if (!sub.isDirectory() || !sub.getName().startsWith("account") || !isAccountDirName(sub.getName())) {
                    continue;
                }
                collectDir(sub, sub.getName(), out);
            }
        }

        File prefsDir = new File(filesDir.getParentFile(), "shared_prefs");
        File[] prefFiles = prefsDir.listFiles();
        if (prefFiles != null) {
            Arrays.sort(prefFiles, Comparator.comparing(File::getName));
            boolean hasAccount0 = false;
            for (File pf : prefFiles) {
                if (!pf.isFile() || pf.length() <= 0) {
                    continue;
                }
                int acc = accountOfConfigName(pf.getName());
                if (acc < 0) {
                    continue;
                }
                if (acc == 0) {
                    if (hasAccount0) {
                        continue;
                    }
                    hasAccount0 = true;
                }
                String entryName = acc == 0 ? "userconfig.xml" : ("userconfig" + acc + ".xml");
                out.add(new Item(pf, entryName, entryName + "（账号 " + (acc + 1) + "）"));
            }
        }
        return out;
    }

    public static int accountOfConfigName(String name) {
        if (name == null) {
            return -1;
        }
        String n = name.toLowerCase(Locale.US);
        if (n.equals("userconfing.xml") || n.equals("userconfig.xml")) {
            return 0;
        }
        if (!n.startsWith("userconfig") || !n.endsWith(".xml")) {
            return -1;
        }
        String tail = n.substring("userconfig".length(), n.length() - 4);
        if (tail.isEmpty()) {
            return -1;
        }
        for (int a = 0; a < tail.length(); a++) {
            if (!Character.isDigit(tail.charAt(a))) {
                return -1;
            }
        }
        try {
            int acc = Integer.parseInt(tail);
            return acc >= 0 && acc < 4 ? acc : -1;
        } catch (Throwable e) {
            return -1;
        }
    }

    private static boolean isAccountDirName(String name) {
        String tail = name.substring("account".length());
        if (tail.isEmpty()) {
            return false;
        }
        for (int a = 0; a < tail.length(); a++) {
            if (!Character.isDigit(tail.charAt(a))) {
                return false;
            }
        }
        return true;
    }

    private static void collectDir(File dir, String prefix, ArrayList<Item> out) {
        File[] list = dir.listFiles();
        if (list == null) {
            return;
        }
        Arrays.sort(list, Comparator.comparing(File::getName));
        for (File f : list) {
            if (!f.isFile() || f.length() <= 0) {
                continue;
            }
            String name = f.getName();
            if (!isAccountDataFile(name)) {
                continue;
            }
            String entry = prefix == null ? name : prefix + "/" + name;
            out.add(new Item(f, entry, entry));
        }
    }

    private static boolean isAccountDataFile(String name) {
        String lower = name.toLowerCase(Locale.US);
        if (!lower.endsWith(".dat")) {
            return false;
        }
        if (lower.startsWith("tgnet")) {
            return true;
        }
        return lower.matches("dc\\d+conf\\.dat");
    }

    // ------------------------------------------------------------ 打包

    /** 打一个 zip 出来，返回打包的文件数 */
    public static int buildZip(File out) throws Exception {
        ArrayList<Item> items = collect();
        if (items.isEmpty()) {
            return 0;
        }
        FileOutputStream fos = new FileOutputStream(out);
        ZipOutputStream zout = new ZipOutputStream(fos);
        zout.setLevel(6);
        byte[] buffer = new byte[16384];
        int ok = 0;
        for (Item it : items) {
            if (!it.file.exists() || it.file.length() <= 0) {
                continue;
            }
            try {
                ZipEntry entry = new ZipEntry(it.entryName);
                entry.setTime(it.file.lastModified());
                zout.putNextEntry(entry);
                FileInputStream in = new FileInputStream(it.file);
                int read;
                while ((read = in.read(buffer)) > 0) {
                    zout.write(buffer, 0, read);
                }
                in.close();
                zout.closeEntry();
                ok++;
            } catch (Throwable ignore) {
            }
        }
        zout.finish();
        zout.close();
        fos.close();
        return ok;
    }

    // ------------------------------------------------------------ 解包

    /** 解 zip 到暂存区，返回 {数据文件, 账号配置, 跳过} */
    public static int[] importZip(File zip, ArrayList<String> logLines) {
        int docs = 0, xml = 0, skipped = 0;
        try {
            InputStream in = new FileInputStream(zip);
            ZipInputStream zin = new ZipInputStream(in);
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String path = entry.getName();
                String base = path.substring(path.lastIndexOf('/') + 1);
                String lower = base.toLowerCase(Locale.US);
                int accountOfDir = accountOfDirName(accountDirOf(path));
                if (accountOfConfigName(base) >= 0) {
                    if (GeekgramAccountImport.stagePrefs(accountOfConfigName(base), zin)) {
                        xml++;
                        if (logLines != null) {
                            logLines.add("账号配置：账号 " + (accountOfConfigName(base) + 1));
                        }
                    } else {
                        skipped++;
                    }
                } else if (lower.endsWith(".dat")) {
                    if (!GeekgramAccountImport.acceptDatName(base)) {
                        skipped++;
                    } else if (GeekgramAccountImport.stageDat(accountOfDir < 0 ? 0 : accountOfDir, base, zin)) {
                        docs++;
                        if (logLines != null) {
                            logLines.add("凭据：" + base + (accountOfDir > 0 ? "（账号 " + (accountOfDir + 1) + "）" : ""));
                        }
                    } else {
                        skipped++;
                    }
                } else {
                    skipped++;
                }
                zin.closeEntry();
            }
            zin.close();
            in.close();
        } catch (Throwable e) {
            FileLog.e(e);
            if (logLines != null) {
                logLines.add("解压失败：" + e.getMessage());
            }
        }
        return new int[]{docs, xml, skipped};
    }

    /** "account2" → 2；认不出返回 -1 */
    public static int accountOfDirName(String dir) {
        if (TextUtils.isEmpty(dir) || !dir.startsWith("account")) {
            return -1;
        }
        String tail = dir.substring("account".length());
        if (tail.isEmpty()) {
            return -1;
        }
        for (int a = 0; a < tail.length(); a++) {
            if (!Character.isDigit(tail.charAt(a))) {
                return -1;
            }
        }
        try {
            return Integer.parseInt(tail);
        } catch (Throwable e) {
            return -1;
        }
    }

    /** 从 zip 内路径里找出 accountN 目录名 */
    public static String accountDirOf(String path) {
        if (TextUtils.isEmpty(path)) {
            return null;
        }
        String[] parts = path.split("/");
        for (String seg : parts) {
            if (seg.startsWith("account")) {
                String tail = seg.substring("account".length());
                if (tail.isEmpty()) {
                    continue;
                }
                boolean allDigits = true;
                for (int a = 0; a < tail.length(); a++) {
                    if (!Character.isDigit(tail.charAt(a))) {
                        allDigits = false;
                        break;
                    }
                }
                if (allDigits) {
                    return seg;
                }
            }
        }
        return null;
    }
}
