package top.nkbe.npatch.share;

public class PatchConfig {

    public final boolean useManager;
    public final boolean debuggable;
    public final boolean overrideVersionCode;
    public final boolean injectProvider;
    public final boolean outputLog;
    public final int overrideVersionCodeValue;
    public final int sigBypassLevel;
    public final String originalSignature;
    public final String appComponentFactory;
    public final LSPConfig lspConfig;
    public final String managerPackageName;
    public final String newPackage;
    public final boolean useMicroG;
    public final boolean hideLibs;
    public final boolean usesCleartextTraffic;
    public final boolean overrideTargetSdk;
    public final int overrideTargetSdkValue;
    public final long originalVersionCode;

    public PatchConfig(
            boolean useManager,
            boolean debuggable,
            boolean overrideVersionCode,
            int overrideVersionCodeValue,
            int sigBypassLevel,
            String originalSignature,
            String appComponentFactory,
            boolean injectProvider,
            boolean outputLog,
            String newPackage,
            boolean useMicroG,
            boolean hideLibs,
            boolean usesCleartextTraffic,
            boolean overrideTargetSdk,
            int overrideTargetSdkValue,
            long originalVersionCode
    ) {
        this.useManager = useManager;
        this.debuggable = debuggable;
        this.overrideVersionCode = overrideVersionCode;
        this.overrideVersionCodeValue = overrideVersionCodeValue;
        this.sigBypassLevel = sigBypassLevel;
        this.originalSignature = originalSignature;
        this.appComponentFactory = appComponentFactory;
        this.injectProvider = injectProvider;
        this.managerPackageName = Constants.MANAGER_PACKAGE_NAME;
        this.newPackage = newPackage;
        this.outputLog = outputLog;
        this.useMicroG = useMicroG;
        this.hideLibs = hideLibs;
        this.usesCleartextTraffic = usesCleartextTraffic;
        this.overrideTargetSdk = overrideTargetSdk;
        this.overrideTargetSdkValue = overrideTargetSdkValue;
        this.originalVersionCode = originalVersionCode;

        this.lspConfig = LSPConfig.instance;
    }

    public PatchConfig(
            boolean useManager,
            boolean debuggable,
            boolean overrideVersionCode,
            int overrideVersionCodeValue,
            int sigBypassLevel,
            String originalSignature,
            String appComponentFactory,
            boolean injectProvider,
            boolean outputLog,
            String newPackage,
            boolean useMicroG,
            boolean hideLibs,
            boolean usesCleartextTraffic,
            boolean overrideTargetSdk,
            int overrideTargetSdkValue
    ) {
        this(
                useManager,
                debuggable,
                overrideVersionCode,
                overrideVersionCodeValue,
                sigBypassLevel,
                originalSignature,
                appComponentFactory,
                injectProvider,
                outputLog,
                newPackage,
                useMicroG,
                hideLibs,
                usesCleartextTraffic,
                overrideTargetSdk,
                overrideTargetSdkValue,
                0L
        );
    }

    public PatchConfig(
            boolean useManager,
            boolean debuggable,
            boolean overrideVersionCode,
            int overrideVersionCodeValue,
            int sigBypassLevel,
            String originalSignature,
            String appComponentFactory,
            boolean injectProvider,
            boolean outputLog,
            String newPackage,
            boolean useMicroG,
            boolean hideLibs,
            boolean usesCleartextTraffic
    ) {
        this(
                useManager,
                debuggable,
                overrideVersionCode,
                overrideVersionCodeValue,
                sigBypassLevel,
                originalSignature,
                appComponentFactory,
                injectProvider,
                outputLog,
                newPackage,
                useMicroG,
                hideLibs,
                usesCleartextTraffic,
                false,
                0
        );
    }

    public PatchConfig(
            boolean useManager,
            boolean debuggable,
            boolean overrideVersionCode,
            int overrideVersionCodeValue,
            int sigBypassLevel,
            String originalSignature,
            String appComponentFactory,
            boolean injectProvider,
            boolean outputLog,
            String newPackage,
            boolean useMicroG,
            boolean hideLibs
    ) {
        this(
                useManager,
                debuggable,
                overrideVersionCode,
                overrideVersionCodeValue,
                sigBypassLevel,
                originalSignature,
                appComponentFactory,
                injectProvider,
                outputLog,
                newPackage,
                useMicroG,
                hideLibs,
                false,
                false,
                0
        );
    }
}
