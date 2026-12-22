package df.root;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Universal, read-only pre-flight compatibility check inspired by a2333c/DFRoot.
 * Does not hardcode a single device model and never modifies system state.
 */
final class DeviceCheck {
    private static final Pattern KMI_PATTERN = Pattern.compile("(\\d+\\.\\d+).*?(android\\d+)");

    private static final String[] KEY_PATHS = {
            "/system/lib64/libc++.so",
            "/system/lib64/libc.so",
            "/apex/com.android.runtime/bin/crash_dump64",
            "/vendor/bin/modprobe",
    };

    static final class Report {
        final String device;
        final String androidAndPatch;
        final String kernel;
        final String kmi;
        final String abi;
        final boolean isArm64;
        final boolean isKernel61;
        final boolean allPathsPresent;
        final int pathsPresent;
        final int pathsTotal;
        final String pathDetails;

        Report(
                String device,
                String androidAndPatch,
                String kernel,
                String kmi,
                String abi,
                boolean isArm64,
                boolean isKernel61,
                int pathsPresent,
                int pathsTotal,
                String pathDetails
        ) {
            this.device = device;
            this.androidAndPatch = androidAndPatch;
            this.kernel = kernel;
            this.kmi = kmi;
            this.abi = abi;
            this.isArm64 = isArm64;
            this.isKernel61 = isKernel61;
            this.pathsPresent = pathsPresent;
            this.pathsTotal = pathsTotal;
            this.allPathsPresent = pathsPresent == pathsTotal;
            this.pathDetails = pathDetails;
        }

        String toPlainText(Context ctx) {
            return "=== PhantomRoot " + BuildConfig.VERSION_NAME + " Device Report ===\n"
                    + "Device: " + device + "\n"
                    + "Android/Patch: " + androidAndPatch + "\n"
                    + "Kernel: " + kernel + "\n"
                    + "KMI: " + kmi + "\n"
                    + "ABI: " + abi + (isArm64 ? " (OK)" : " (NOT arm64-v8a)") + "\n"
                    + "Paths (" + pathsPresent + "/" + pathsTotal + "):\n" + pathDetails
                    + (isKernel61 ? "Note: Kernel 6.1 may include upstream/accidental mitigation.\n" : "")
                    + "Hook flag (/dev/df): " + (new File("/dev/df").exists() ? "present" : "absent") + "\n";
        }
    }

    static Report inspect() {
        String device = Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")";
        String androidAndPatch = "Android " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ") · " + Build.VERSION.SECURITY_PATCH;
        String kernel = System.getProperty("os.version");
        if (kernel == null || kernel.isEmpty()) kernel = "unknown";

        String kmi = inferKmi(kernel);
        String[] abis = Build.SUPPORTED_ABIS != null ? Build.SUPPORTED_ABIS : new String[0];
        String abi = abis.length > 0 ? Arrays.toString(abis) : "unknown";
        boolean isArm64 = Arrays.asList(abis).contains("arm64-v8a");
        boolean isKernel61 = kernel.startsWith("6.1.") || kmi.endsWith("-6.1");

        int ok = 0;
        StringBuilder details = new StringBuilder();
        for (String p : KEY_PATHS) {
            boolean exists = new File(p).exists();
            if (exists) ok++;
            details.append(exists ? "  [OK] " : "  [?] ").append(p).append('\n');
        }
        return new Report(device, androidAndPatch, kernel, kmi, abi, isArm64, isKernel61, ok, KEY_PATHS.length, details.toString());
    }

    private static String inferKmi(String kernel) {
        Matcher m = KMI_PATTERN.matcher(kernel);
        if (m.find()) {
            return m.group(2) + "-" + m.group(1);
        }
        if (kernel.matches("^\\d+\\.\\d+.*")) {
            int dot1 = kernel.indexOf('.');
            int dot2 = kernel.indexOf('.', dot1 + 1);
            String ver = dot2 > 0 ? kernel.substring(0, dot2) : kernel;
            return "unknown-" + ver;
        }
        return "unknown";
    }
}
