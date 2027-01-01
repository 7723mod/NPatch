package top.nkbe.npatch.loader;

import android.content.pm.Signature;

import org.junit.Assert;
import org.junit.Test;

import top.nkbe.npatch.share.Constants;

public class SigBypassTest {

    private static final class LegacySigningDetails {
        @SuppressWarnings("unused")
        Signature[] signatures;
        @SuppressWarnings("unused")
        Signature[] pastSigningCertificates;
    }

    private static final class ModernSigningDetails {
        @SuppressWarnings("unused")
        Signature[] mSignatures;
        @SuppressWarnings("unused")
        Signature[] mPastSigningCertificates;
    }

    @Test
    public void testShouldHookGetPackageInfoForLevelIncludesHigh() {
        Assert.assertFalse(SigBypass.shouldHookGetPackageInfoForLevel(Constants.SIGBYPASS_NONE));
        Assert.assertFalse(SigBypass.shouldHookGetPackageInfoForLevel(Constants.SIGBYPASS_BASIC));
        Assert.assertTrue(SigBypass.shouldHookGetPackageInfoForLevel(Constants.SIGBYPASS_HIGH));
        Assert.assertTrue(SigBypass.shouldHookGetPackageInfoForLevel(Constants.SIGBYPASS_EXTREME));
        Assert.assertTrue(SigBypass.shouldHookGetPackageInfoForLevel(Constants.SIGBYPASS_SECCOMP));
    }

    @Test
    public void testReplaceSignatureFieldSupportsLegacyAndModernSigningDetails() {
        Signature oldSig = new Signature(new byte[]{1});
        Signature oldPast = new Signature(new byte[]{2});
        Signature replacement = new Signature(new byte[]{9});

        LegacySigningDetails legacy = new LegacySigningDetails();
        legacy.signatures = new Signature[]{oldSig};
        legacy.pastSigningCertificates = new Signature[]{oldPast};

        Assert.assertTrue(SigBypass.replaceSignatureFieldIfPresent(
                legacy, new Signature[]{replacement}, "mSignatures", "signatures"));
        Assert.assertTrue(SigBypass.replaceSignatureFieldIfPresent(
                legacy, new Signature[]{replacement}, "mPastSigningCertificates", "pastSigningCertificates"));
        Assert.assertEquals(1, legacy.signatures.length);
        Assert.assertNotSame(oldSig, legacy.signatures[0]);
        Assert.assertEquals(1, legacy.pastSigningCertificates.length);
        Assert.assertNotSame(oldPast, legacy.pastSigningCertificates[0]);

        ModernSigningDetails modern = new ModernSigningDetails();
        modern.mSignatures = new Signature[]{oldSig, oldPast};
        modern.mPastSigningCertificates = new Signature[]{oldPast};

        Assert.assertTrue(SigBypass.replaceSignatureFieldIfPresent(
                modern, new Signature[]{replacement}, "mSignatures", "signatures"));
        Assert.assertTrue(SigBypass.replaceSignatureFieldIfPresent(
                modern, new Signature[]{replacement}, "mPastSigningCertificates", "pastSigningCertificates"));
        Assert.assertEquals(1, modern.mSignatures.length);
        Assert.assertNotSame(oldSig, modern.mSignatures[0]);
        Assert.assertEquals(1, modern.mPastSigningCertificates.length);
        Assert.assertNotSame(oldPast, modern.mPastSigningCertificates[0]);
    }

    @Test
    public void testReplaceSignatureFieldReturnsFalseWhenMissingOrEmpty() {
        LegacySigningDetails empty = new LegacySigningDetails();
        Signature replacement = new Signature(new byte[]{9});
        Assert.assertFalse(SigBypass.replaceSignatureFieldIfPresent(
                empty, new Signature[]{replacement}, "mSignatures", "signatures"));
        Assert.assertFalse(SigBypass.replaceSignatureFieldIfPresent(
                null, new Signature[]{replacement}, "mSignatures"));
        LegacySigningDetails populated = new LegacySigningDetails();
        populated.signatures = new Signature[]{new Signature(new byte[]{1})};
        Assert.assertFalse(SigBypass.replaceSignatureFieldIfPresent(
                populated, new Signature[0], "signatures"));
        Assert.assertEquals(1, populated.signatures.length);
    }
}
