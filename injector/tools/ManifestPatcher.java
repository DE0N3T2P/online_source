import com.wind.meditor.core.ManifestEditor;
import com.wind.meditor.property.AttributeItem;
import com.wind.meditor.property.ModificationProperty;
import com.wind.meditor.utils.NodeValue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Add the injector Activity and bump version in Philot's binary manifest. */
public class ManifestPatcher {
    public static void main(String[] args) throws Exception {
        String apk = args[0];
        String out = args[1];
        String versionName = args[2];
        int versionCode = Integer.parseInt(args[3]);
        String activity = args.length > 4 ? args[4] : "com.philot.app.inject.InjectActivity";
        boolean withProvider = args.length <= 5 || !"0".equals(args[5]);

        byte[] manifest;
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry("AndroidManifest.xml");
            if (entry == null) throw new IllegalStateException("no AndroidManifest.xml");
            try (InputStream is = zip.getInputStream(entry)) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] tmp = new byte[8192];
                int n;
                while ((n = is.read(tmp)) > 0) buf.write(tmp, 0, n);
                manifest = buf.toByteArray();
            }
        }

        ModificationProperty property = new ModificationProperty();
        ModificationProperty.Activity act = new ModificationProperty.Activity(activity);
        act.setExported(Boolean.FALSE);
        property.addActivity(act);
        property.addUsesPermission("android.permission.REQUEST_INSTALL_PACKAGES");
        // Shizuku 客户端声明（从 provider AAR 清单合并而来，手工打包不能漏）
        property.addUsesPermission("moe.shizuku.manager.permission.API_V23");
        property.addMetaData(new ModificationProperty.MetaData("moe.shizuku.client.V3_SUPPORT", "true"));

        // Shizuku 用来绑定本应用的权限状态（包一层 SafeShizukuProvider，防 onCreate 异常）
        if (withProvider) {
            java.util.List<AttributeItem> shizuku = new java.util.ArrayList<>();
            shizuku.add(new AttributeItem("name", "rikka.shizuku.ShizukuProvider"));
            shizuku.add(new AttributeItem("authorities", "com.philot.app.shizuku"));
            shizuku.add(new AttributeItem("enabled", Boolean.TRUE));
            shizuku.add(new AttributeItem("exported", Boolean.TRUE));
            shizuku.add(new AttributeItem("multiprocess", Boolean.FALSE));
            shizuku.add(new AttributeItem("permission", "android.permission.INTERACT_ACROSS_USERS_FULL"));
            property.addProvider(shizuku, null);
        }

        property.addManifestAttribute(new AttributeItem(NodeValue.Manifest.VERSION_CODE, versionCode));
        property.addManifestAttribute(new AttributeItem(NodeValue.Manifest.VERSION_NAME, versionName));

        try (InputStream in = new ByteArrayInputStream(manifest);
             OutputStream os = new FileOutputStream(out)) {
            new ManifestEditor(in, os, property).processManifest();
        }
        System.out.println("manifest written: " + out);
    }
}
