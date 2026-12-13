package frb.axeron.manager.ai;

import java.io.IOException;

/** JNI bridge kept independent of Android APIs so the actual engine can be tested on a host JVM. */
public final class OfflineInference {
    static { System.loadLibrary("ax_offline"); }

    private OfflineInference() {}

    public static native byte[] generate(byte[] modelPath, byte[] question) throws IOException;
}
