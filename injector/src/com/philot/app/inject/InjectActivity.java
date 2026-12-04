package com.philot.app.inject;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import rikka.shizuku.Shizuku;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Philot 0.2.0 内置的灌注页：无 Root 时用 NPatch 把 Philot 自身嵌入 Phigros 副本；
 * Root 时引导用户走 LSPosed。UI 配色从 Philot 的 Theme 反射，尽量贴近原版。
 */
public class InjectActivity extends Activity {

    private static final int REQ_TARGET = 3001;
    private static final int REQ_SAVE = 3002;
    private static final int REQ_SHIZUKU = 3100;
    private static final String TARGET_PACKAGE = "com.PigeonGames.Phigros";
    private static final String ACTION_INSTALL_RESULT = "com.philot.app.inject.INSTALL_RESULT";
    private static final String MODULE_ACTIVITY = "com.philot.app.inject.InjectActivity";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final List<File> targetApks = new ArrayList<>();

    private Palette p;

    private ScrollView panelNoRoot;
    private TextView tvShizukuStatus;

    private TextView tvTargets;
    private EditText etPkg;
    private EditText etLabel;
    private Button btnStart;
    private ProgressBar progress;
    private TextView tvStatus;
    private TextView tvLog;
    private ScrollView logScroll;
    private Button btnInstall;
    private Button btnSave;


    private File inDir;
    private File outDir;
    private File cacheRoot;
    private File pendingSave;

    private List<File> lastOutputs = Collections.emptyList();
    private String lastPackage = "";
    private String lastLabel = "";

    private BroadcastReceiver installReceiver;

    private IExtractService extractService;
    private Shizuku.UserServiceArgs userServiceArgs;
    private volatile boolean shizukuBinding;

    private final Shizuku.OnRequestPermissionResultListener permissionListener =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode != REQ_SHIZUKU) return;
                    if (grantResult == PackageManager.PERMISSION_GRANTED) {
                        ui.post(InjectActivity.this::bindAndExtract);
                    } else {
                        ui.post(() -> toast("Shizuku 权限被拒绝"));
                    }
                }
            };

    private final ServiceConnection userServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            shizukuBinding = false;
            extractService = IExtractService.Stub.asInterface(service);
            ui.post(() -> {
                if (tvShizukuStatus != null) tvShizukuStatus.setText("Shizuku：UserService 已连接");
                toast("Shizuku 已连接，开始提取");
            });
            new Thread(InjectActivity.this::doExtract).start();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            extractService = null;
            shizukuBinding = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        p = Palette.load(this);

        cacheRoot = new File(getCacheDir(), "philot-inject");
        inDir = new File(cacheRoot, "in");
        outDir = new File(cacheRoot, "out");
        inDir.mkdirs();
        outDir.mkdirs();
        System.setProperty("java.io.tmpdir", getCacheDir().getAbsolutePath());

        applyWindow();
        buildUi();
        loadCachedTargets();
        registerInstallReceiver();
        try {
            Shizuku.addRequestPermissionResultListener(permissionListener);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            Shizuku.removeRequestPermissionResultListener(permissionListener);
        } catch (Throwable ignored) {
        }
        if (installReceiver != null) {
            try {
                unregisterReceiver(installReceiver);
            } catch (Throwable ignored) {
            }
        }
    }

    private void applyWindow() {
        try {
            Window w = getWindow();
            w.setStatusBarColor(p.bg);
            w.setNavigationBarColor(p.bg);
            if (Build.VERSION.SDK_INT >= 26) {
                View decor = w.getDecorView();
                int flags = decor.getSystemUiVisibility();
                if (!p.dark) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                } else {
                    flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                }
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------- UI

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable roundedStroke(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = rounded(color, radiusDp);
        d.setStroke(dp(strokeDp), strokeColor);
        return d;
    }

    private TextView label(String text, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        return tv;
    }

    private TextView sectionLabel(String text) {
        TextView tv = label(text, 12, p.textSub);
        tv.setPadding(0, dp(14), 0, dp(6));
        return tv;
    }

    private Button primaryButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(p.onAccent);
        b.setBackground(rounded(p.accent, 14));
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        return b;
    }

    private Button secondaryButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(p.textMain);
        b.setBackground(roundedStroke(p.cardBg, 14, p.border, 1));
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        return b;
    }

    private void buildUi() {        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(p.bg);

        // 顶栏
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(10), dp(12), dp(4));

        TextView back = label("‹", 30, p.textMain);
        back.setPadding(dp(8), 0, dp(10), dp(2));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        topBar.addView(back);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = label("免root安装", 20, p.textMain);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        titleBox.addView(title);
        TextView sub = label("内部开发版 · 仅限开发者自用", 11, p.textSub);
        titleBox.addView(sub);
        topBar.addView(titleBox);
        root.addView(topBar);

        FrameLayout panels = new FrameLayout(this);
        LinearLayout.LayoutParams panelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        panels.setLayoutParams(panelLp);
        root.addView(panels, panelLp);

        panelNoRoot = buildNoRootPanel();
        panels.addView(panelNoRoot);

        setContentView(root);
    }

    private TextView tabView(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(9), dp(8), dp(9));
        return tv;
    }

    private ScrollView buildNoRootPanel() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(4), dp(16), dp(28));
        scroll.addView(box);

        box.addView(sectionLabel("① 选择 Phigros 安装包"));
        Button extract = secondaryButton("从已安装的 Phigros 提取（Shizuku）");
        extract.setOnClickListener(v -> requestShizukuExtract());
        box.addView(extract);

        tvShizukuStatus = label("Shizuku：未检测", 11, p.textSub);
        tvShizukuStatus.setPadding(0, dp(6), 0, 0);
        box.addView(tvShizukuStatus);
        TextView orHint = label("或手动选择 APK 文件（split 可一次多选）", 11, p.textSub);
        orHint.setPadding(0, dp(6), 0, dp(2));
        box.addView(orHint);
        Button pick = secondaryButton("选择 APK 文件");
        pick.setOnClickListener(v -> pickTargets());
        box.addView(pick);

        tvTargets = label("尚未选择。", 12, p.textSub);
        tvTargets.setPadding(0, dp(6), 0, 0);
        box.addView(tvTargets);

        box.addView(sectionLabel("② 共存设置"));
        TextView pkgHint = label("新包名（与原版不同才能同时安装）", 11, p.textSub);
        box.addView(pkgHint);
        etPkg = new EditText(this);
        etPkg.setHint("com.PigeonGames.Phigros.philot");
        etPkg.setSingleLine(true);
        etPkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        etPkg.setTextColor(p.textMain);
        etPkg.setHintTextColor(p.textSub);
        etPkg.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        etPkg.setBackground(rounded(p.inputBg, 12));
        etPkg.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.addView(etPkg);

        TextView labelHint = label("显示名（留空则沿用原版名称）", 11, p.textSub);
        labelHint.setPadding(0, dp(10), 0, 0);
        box.addView(labelHint);
        etLabel = new EditText(this);
        etLabel.setSingleLine(true);
        etLabel.setHint("留空则沿用原版名称");
        etLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        etLabel.setTextColor(p.textMain);
        etLabel.setBackground(rounded(p.inputBg, 12));
        etLabel.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.addView(etLabel);

        btnStart = primaryButton("开始安装");
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        startLp.topMargin = dp(16);
        btnStart.setLayoutParams(startLp);
        btnStart.setOnClickListener(v -> startPatch());
        box.addView(btnStart);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
        plp.topMargin = dp(10);
        progress.setLayoutParams(plp);
        box.addView(progress);

        tvStatus = label("待命", 12, p.textSub);
        tvStatus.setPadding(0, dp(6), 0, 0);
        box.addView(tvStatus);

        tvLog = new TextView(this);
        tvLog.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tvLog.setTypeface(android.graphics.Typeface.MONOSPACE);
        tvLog.setTextColor(Color.rgb(150, 226, 160));
        tvLog.setText("引擎: NPatch v1.1.0 (GPLv3)\n");
        logScroll = new ScrollView(this);
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(190));
        logLp.topMargin = dp(10);
        logScroll.setLayoutParams(logLp);
        GradientDrawable logBg = rounded(0xFF11161E, 12);
        logScroll.setBackground(logBg);
        logScroll.addView(tvLog);
        tvLog.setPadding(dp(10), dp(8), dp(10), dp(8));
        box.addView(logScroll);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(10), 0, 0);
        btnInstall = secondaryButton("安装产物");
        btnInstall.setEnabled(false);
        btnInstall.setOnClickListener(v -> installOutputs());
        btnSave = secondaryButton("另存为…");
        btnSave.setEnabled(false);
        btnSave.setOnClickListener(v -> saveOutputs());
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionLp.setMargins(0, 0, dp(10), 0);
        actions.addView(btnInstall, actionLp);
        actions.addView(btnSave);
        box.addView(actions);

        TextView foot = label("产物会重签，与原版签名不同；首次安装需要允许安装未知来源应用。", 11, p.textSub);
        foot.setPadding(0, dp(14), 0, 0);
        box.addView(foot);

        return scroll;
    }

    // ------------------------------------------------------------- 文件选择

    private void pickTargets() {
        if (busy.get()) {
            toast("正在安装，稍等");
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_TARGET);
        } catch (Throwable t) {
            toast("打不开文件选择器: " + t.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_TARGET) {
            List<Uri> uris = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (!uris.isEmpty()) copySelection(uris);
        } else if (requestCode == REQ_SAVE) {
            Uri dst = data.getData();
            if (dst != null) copyToUri(pendingSave, dst);
        }
    }

    private void loadCachedTargets() {
        try {
            File dir = new File(inDir, "target");
            File[] files = dir.listFiles();
            if (files == null) return;
            List<File> list = new ArrayList<>();
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".apk")) list.add(f);
            }
            if (list.isEmpty()) return;
            Collections.sort(list, Comparator.comparing(File::getName));
            targetApks.clear();
            targetApks.addAll(list);
            long total = 0;
            for (File f : list) total += f.length();
            tvTargets.setText(joinNames(list) + "\n共 " + list.size() + " 个，"
                    + (total / (1 << 20)) + " MB");
            String pkg = readPackage(list.get(0));
            if (pkg != null && !pkg.isEmpty()) etPkg.setText(pkg + ".philot");
        } catch (Throwable ignored) {
        }
    }

    private void copySelection(List<Uri> uris) {
        setBusy(true, "正在复制安装包…");
        new Thread(() -> {
            List<File> copied = new ArrayList<>();
            try {
                File dir = new File(inDir, "target");
                dir.mkdirs();
                for (int idx = 0; idx < uris.size(); idx++) {
                    Uri u = uris.get(idx);
                    String name = displayName(u);
                    if (name == null || name.trim().isEmpty()) name = "target-" + idx + ".apk";
                    if (!name.toLowerCase(Locale.US).endsWith(".apk")) name = name + ".apk";
                    File f = new File(dir, idx + "-" + name);
                    copyToFile(u, f);
                    copied.add(f);
                }
                ui.post(() -> {
                    targetApks.clear();
                    targetApks.addAll(copied);
                    long total = 0;
                    for (File f : targetApks) total += f.length();
                    tvTargets.setText(joinNames(targetApks) + "\n共 " + targetApks.size() + " 个，"
                            + (total / (1 << 20)) + " MB");
                    String pkg = readPackage(targetApks.get(0));
                    if (pkg != null && !pkg.isEmpty()) etPkg.setText(pkg + ".philot");
                    setBusy(false, "就绪");
                });
            } catch (Throwable t) {
                ui.post(() -> {
                    setBusy(false, "复制失败");
                    appendLine("复制失败: " + t);
                });
            }
        }).start();
    }

    private String joinNames(List<File> files) {
        StringBuilder sb = new StringBuilder();
        for (File f : files) {
            if (sb.length() > 0) sb.append('\n');
            sb.append("· ").append(realName(f));
        }
        return sb.toString();
    }

    private String realName(File f) {
        String n = f.getName();
        int dash = n.indexOf('-');
        return dash > 0 ? n.substring(dash + 1) : n;
    }

    private String displayName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Throwable ignored) {
        }
        String s = uri.getLastPathSegment();
        return s == null ? "apk" : s;
    }

    private void copyToFile(Uri uri, File dst) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16)) {
            if (in == null) throw new IOException("无法读取 " + uri);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    // ------------------------------------------------------------- Shizuku 提取

    private void requestShizukuExtract() {
        if (busy.get()) {
            toast("正在处理，稍等");
            return;
        }
        try {
            if (!Shizuku.pingBinder()) {
                tvShizukuStatus.setText("Shizuku：未运行，请先启动 Shizuku");
                toast("Shizuku 未运行，请先启动 Shizuku");
                return;
            }
            tvShizukuStatus.setText("Shizuku：已连接（uid=" + Shizuku.getUid() + "）");
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                tvShizukuStatus.setText("Shizuku：等待授权…");
                Shizuku.requestPermission(REQ_SHIZUKU);
                toast("已请求 Shizuku 授权，请在弹窗中允许");
                return;
            }
            tvShizukuStatus.setText("Shizuku：已授权");
            bindAndExtract();
        } catch (Throwable t) {
            tvShizukuStatus.setText("Shizuku：不可用 " + t.getMessage());
            toast("Shizuku 不可用: " + t.getMessage());
        }
    }

    private void bindAndExtract() {
        if (shizukuBinding) return;
        shizukuBinding = true;
        setBusy(true, "连接 Shizuku…");
        try {
            userServiceArgs = new Shizuku.UserServiceArgs(
                    new ComponentName(getPackageName(), ExtractService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("extract")
                    .version(1)
                    .tag("philot-extract");
            Shizuku.bindUserService(userServiceArgs, userServiceConnection);
        } catch (Throwable t) {
            shizukuBinding = false;
            setBusy(false, "Shizuku 连接失败");
            toast("Shizuku 连接失败: " + t.getMessage());
        }
    }

    private void doExtract() {
        try {
            String[] paths = extractService.listApkPaths(TARGET_PACKAGE);
            if (paths == null || paths.length == 0) {
                ui.post(() -> {
                    setBusy(false, "未找到 Phigros");
                    toast("没有找到已安装的 Phigros");
                });
                return;
            }
            File dir = new File(inDir, "target");
            dir.mkdirs();
            List<File> out = new ArrayList<>();
            for (int i = 0; i < paths.length; i++) {
                String path = paths[i];
                String name = new File(path).getName();
                File dst = new File(dir, i + "-" + name);
                final String logLine = "提取 " + path;
                ui.post(() -> appendLine(logLine));
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16)) {
                    long off = 0;
                    while (true) {
                        byte[] chunk = extractService.readChunk(path, off, 256 * 1024);
                        if (chunk == null || chunk.length == 0) break;
                        os.write(chunk);
                        off += chunk.length;
                    }
                }
                out.add(dst);
            }
            ui.post(() -> {
                targetApks.clear();
                targetApks.addAll(out);
                long total = 0;
                for (File f : targetApks) total += f.length();
                tvTargets.setText(joinNames(targetApks) + "\n共 " + targetApks.size() + " 个，"
                        + (total / (1 << 20)) + " MB");
                String pkg = readPackage(targetApks.get(0));
                if (pkg != null && !pkg.isEmpty()) etPkg.setText(pkg + ".philot");
                setBusy(false, "已提取 " + out.size() + " 个 APK");
            });
        } catch (Throwable t) {
            ui.post(() -> {
                setBusy(false, "提取失败");
                appendLine("提取失败: " + t);
            });
        } finally {
            try {
                if (userServiceArgs != null) {
                    Shizuku.unbindUserService(userServiceArgs, userServiceConnection, true);
                }
            } catch (Throwable ignored) {
            }
            extractService = null;
        }
    }

    // ------------------------------------------------------------- 引擎

    private String readPackage(File apk) {
        try {
            Class<?> mp = Class.forName("top.nkbe.npatch.patch.util.ManifestParser");
            Method m = mp.getMethod("parseManifestFile", String.class);
            Object pair = m.invoke(null, apk.getAbsolutePath());
            return pair == null ? null : String.valueOf(pair.getClass().getField("packageName").get(pair));
        } catch (Throwable t) {
            return null;
        }
    }

    private void startPatch() {
        if (busy.get()) return;
        if (targetApks.isEmpty()) {
            toast("先选择 Phigros 安装包");
            return;
        }
        final String pkg = etPkg.getText().toString().trim();
        final String label = etLabel.getText().toString().trim();
        if (!pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")) {
            toast("包名不合法");
            return;
        }
        // 显示名留空时沿用原版名称，不传 --name
        String origin = readPackage(targetApks.get(0));
        if (origin != null && origin.equals(pkg)) {
            toast("新包名不能与原包名相同");
            return;
        }
        long need = 0;
        for (File f : targetApks) need += f.length();
        need *= 2;
        if (cacheRoot.getUsableSpace() < need + (64L << 20)) {
            toast(String.format(Locale.US, "空间不足：约需 %d MB", need / (1 << 20)));
            return;
        }

        final String modulePath = getApplicationInfo().sourceDir;
        setBusy(true, "安装中…");
        btnInstall.setEnabled(false);
        btnSave.setEnabled(false);
        lastOutputs = Collections.emptyList();

        new Thread(() -> {
            PrintStream oldOut = System.out;
            PrintStream oldErr = System.err;
            try {
                cleanDirectory(outDir);
                List<String> args = new ArrayList<>();
                args.add("-o"); args.add(outDir.getAbsolutePath());
                args.add("-f");
                args.add("-p"); args.add(pkg);
                if (!label.isEmpty()) {
                    args.add("--name"); args.add(label);
                }
                args.add("-l"); args.add("2");
                args.add("-npa");
                args.add("-m"); args.add(modulePath);
                for (File t : targetApks) args.add(t.getAbsolutePath());

                final String cmdLine = "$ NPatch " + String.join(" ", args);
                ui.post(() -> appendLine(cmdLine));
                PrintStream capture = new PrintStream(new LineSink(this), true, "UTF-8");
                System.setOut(capture);
                System.setErr(capture);

                runEngine(args);

                List<File> outputs = new ArrayList<>();
                File[] files = outDir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (f.isFile() && f.getName().endsWith("-npatched.apk")) outputs.add(f);
                    }
                }
                Collections.sort(outputs, Comparator.comparing(File::getName));

                System.setOut(oldOut);
                System.setErr(oldErr);
                capture.flush();
                if (outputs.isEmpty()) throw new IOException("引擎结束但没有产物，检查日志");

                lastOutputs = outputs;
                lastPackage = pkg;
                lastLabel = label.isEmpty() ? "patched" : label;
                final int count = outputs.size();
                ui.post(() -> {
                    setBusy(false, "完成：生成 " + count + " 个补丁包");
                    btnInstall.setEnabled(true);
                    btnSave.setEnabled(true);
                    appendLine("完成，产物 " + count + " 个");
                });
            } catch (Throwable t) {
                System.setOut(oldOut);
                System.setErr(oldErr);
                Throwable cause = t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t;
                final String msg = String.valueOf(cause);
                ui.post(() -> {
                    setBusy(false, "失败");
                    appendLine("✗ " + msg);
                    btnInstall.setEnabled(false);
                    btnSave.setEnabled(false);
                });
            }
        }).start();
    }

    private void runEngine(List<String> args) throws Throwable {
        ClassLoader cl = InjectActivity.class.getClassLoader();
        Class<?> loggerCls = Class.forName("top.nkbe.npatch.patch.util.Logger", true, cl);
        Object logger = Class.forName("top.nkbe.npatch.patch.util.JavaLogger", true, cl)
                .getDeclaredConstructor().newInstance();
        Class<?> engineCls = Class.forName("top.nkbe.npatch.patch.NPatch", true, cl);
        Constructor<?> ctor = engineCls.getConstructor(loggerCls, String[].class);
        Object engine = ctor.newInstance(logger, (Object) args.toArray(new String[0]));
        engineCls.getMethod("doCommandLine").invoke(engine);
    }

    // ------------------------------------------------------------- 产物

    private File packageForSaving() {
        if (lastOutputs.isEmpty()) return null;
        if (lastOutputs.size() == 1) {
            File out = new File(outDir, sanitize(lastLabel) + "-npatched.apk");
            try {
                copyFile(lastOutputs.get(0), out);
                return out;
            } catch (IOException e) {
                return lastOutputs.get(0);
            }
        }
        File apks = new File(outDir, sanitize(lastLabel) + ".apks");
        try {
            zipApks(lastOutputs, apks);
            return apks;
        } catch (IOException e) {
            toast("打包 .apks 失败: " + e.getMessage());
            return null;
        }
    }

    private void saveOutputs() {
        if (lastOutputs.isEmpty()) return;
        setBusy(true, "准备产物…");
        new Thread(() -> {
            final File src = packageForSaving();
            ui.post(() -> {
                setBusy(false, "就绪");
                if (src == null) return;
                pendingSave = src;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(src.getName().endsWith(".apks") ? "application/octet-stream"
                        : "application/vnd.android.package-archive");
                i.putExtra(Intent.EXTRA_TITLE, src.getName());
                try {
                    startActivityForResult(i, REQ_SAVE);
                } catch (Throwable t) {
                    toast("无法打开保存界面");
                }
            });
        }).start();
    }

    private void copyToUri(File src, Uri dst) {
        if (src == null || !src.isFile()) return;
        setBusy(true, "保存中…");
        new Thread(() -> {
            try (InputStream in = new BufferedInputStream(new FileInputStream(src), 1 << 16);
                 OutputStream out = getContentResolver().openOutputStream(dst)) {
                if (out == null) throw new IOException("无法写入");
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                ui.post(() -> toast("已保存"));
            } catch (Throwable t) {
                ui.post(() -> toast("保存失败: " + t.getMessage()));
            } finally {
                ui.post(() -> setBusy(false, "就绪"));
            }
        }).start();
    }

    private String entryNameFor(File f) {
        String split = readSplitName(f);
        if (split == null || split.isEmpty()) return "base.apk";
        return "split_" + split.replaceAll("[^A-Za-z0-9._-]", "_") + ".apk";
    }

    private String readSplitName(File apk) {
        try {
            Class<?> mp = Class.forName("top.nkbe.npatch.patch.util.ManifestParser");
            Method m = mp.getMethod("parseManifestFile", String.class);
            Object pair = m.invoke(null, apk.getAbsolutePath());
            if (pair == null) return null;
            Object v = pair.getClass().getField("splitName").get(pair);
            return v == null ? null : v.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private void installOutputs() {
        if (lastOutputs.isEmpty()) return;
        int bases = 0;
        for (File f : lastOutputs) if ("base.apk".equals(entryNameFor(f))) bases++;
        if (bases > 1) {
            toast("一次只能安装一个应用");
            return;
        }
        if (!getPackageManager().canRequestPackageInstalls()) {
            toast("请允许本应用安装未知来源应用");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {
            }
            return;
        }
        setBusy(true, "准备安装…");
        new Thread(() -> {
            try {
                PackageInstaller installer = getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(lastPackage);
                int sessionId = installer.createSession(params);
                Intent result = new Intent(ACTION_INSTALL_RESULT).setPackage(getPackageName());
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent pending = PendingIntent.getBroadcast(this, 4001, result, flags);
                try (PackageInstaller.Session session = installer.openSession(sessionId)) {
                    for (File f : lastOutputs) {
                        try (InputStream in = new BufferedInputStream(new FileInputStream(f), 1 << 16);
                             OutputStream out = session.openWrite(entryNameFor(f), 0, f.length())) {
                            byte[] buf = new byte[1 << 16];
                            int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        }
                    }
                    session.commit(pending.getIntentSender());
                }
                ui.post(() -> setBusy(false, "已提交安装请求"));
            } catch (Throwable t) {
                ui.post(() -> {
                    setBusy(false, "安装失败");
                    appendLine("安装失败: " + t);
                });
            }
        }).start();
    }

    private void zipApks(List<File> outputs, File dst) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(dst), 1 << 16))) {
            for (File f : outputs) {
                ZipEntry ze = new ZipEntry(entryNameFor(f));
                ze.setMethod(ZipEntry.STORED);
                ze.setSize(f.length());
                ze.setCompressedSize(f.length());
                CRC32 crc = new CRC32();
                try (InputStream in = new BufferedInputStream(new FileInputStream(f), 1 << 16)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) crc.update(buf, 0, n);
                }
                ze.setCrc(crc.getValue());
                zos.putNextEntry(ze);
                try (InputStream in = new BufferedInputStream(new FileInputStream(f), 1 << 16)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                }
                zos.closeEntry();
            }
        }
    }

    private void copyFile(File src, File dst) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(src), 1 << 16);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static String sanitize(String s) {
        String v = s == null ? "patched" : s.replaceAll("[\\\\/:*?\"<>|\\s]", "_").trim();
        return v.isEmpty() ? "patched" : v;
    }

    private void registerInstallReceiver() {
        installReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                appendLine("安装状态: " + status);
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try {
                            startActivity(confirm);
                        } catch (Throwable t) {
                            toast("无法打开安装确认: " + t.getMessage());
                        }
                    }
                    toast("请在系统弹窗中确认安装");
                    return;
                }
                if (status == PackageInstaller.STATUS_SUCCESS) {
                    toast("安装成功");
                } else {
                    String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    toast("安装失败: " + status + " " + (msg == null ? "" : msg));
                }
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_INSTALL_RESULT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(installReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(installReceiver, filter);
        }
    }

    // ------------------------------------------------------------- 杂项

    private void setBusy(boolean b, String status) {
        busy.set(b);
        btnStart.setEnabled(!b);
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        tvStatus.setText(status);
    }

    void postEngineLine(String line) {
        if (line == null) return;
        ui.post(() -> appendLine(line));
    }

    private void appendLine(String line) {
        CharSequence cur = tvLog.getText();
        String text = (cur == null ? "" : cur.toString()) + line + "\n";
        String[] lines = text.split("\n", -1);
        if (lines.length > 300) {
            StringBuilder sb = new StringBuilder();
            for (int i = lines.length - 300; i < lines.length; i++) sb.append(lines[i]).append('\n');
            text = sb.toString();
        }
        tvLog.setText(text);
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void cleanDirectory(File dir) {
        if (dir == null) return;
        File[] kids = dir.listFiles();
        if (kids != null) {
            for (File k : kids) deleteRecursively(k);
        }
    }

    private void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursively(k);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static final class LineSink extends OutputStream {
        private final InjectActivity act;
        private final java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream();

        LineSink(InjectActivity act) {
            this.act = act;
        }

        @Override
        public synchronized void write(int b) {
            if (b == '\n') {
                flushLine();
            } else if (b != '\r') {
                line.write(b);
            }
        }

        @Override
        public synchronized void write(byte[] b, int off, int len) {
            for (int i = 0; i < len; i++) write(b[off + i]);
        }

        private void flushLine() {
            String s = new String(line.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            line.reset();
            act.postEngineLine(s);
        }
    }
}
