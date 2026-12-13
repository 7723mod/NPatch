package top.nkbe.npatch.loader;

import org.junit.Assert;
import org.junit.Test;

import java.lang.reflect.Executable;
import java.util.ArrayList;
import java.util.List;

public class StartupDeopterTest {

    @SuppressWarnings("unused")
    private abstract static class SampleFrameworkClass {
        void makeApplication(boolean force) {}

        void makeApplicationInner(boolean force, int flags) {}

        void makeApplicationInner(boolean force, int flags, boolean extra) {}

        abstract void makeApplicationAbstract();

        native void makeApplicationNative();

        void newApplication(String name) {}

        static void newApplication(Class<?> clazz) {}

        void unrelatedMethod() {}
    }

    @Test
    public void testDeoptPrefixMatchesConcreteOverloadsOnly() {
        List<String> deopted = new ArrayList<>();
        int count = StartupDeopter.deoptPrefix(SampleFrameworkClass.class, "makeApplication", exec -> {
            deopted.add(exec.getName() + "/" + exec.getParameterCount());
            return true;
        });

        Assert.assertEquals(3, count);
        Assert.assertTrue(deopted.contains("makeApplication/1"));
        Assert.assertTrue(deopted.contains("makeApplicationInner/2"));
        Assert.assertTrue(deopted.contains("makeApplicationInner/3"));
        Assert.assertFalse(deopted.contains("makeApplicationAbstract/0"));
        Assert.assertFalse(deopted.contains("makeApplicationNative/0"));
        Assert.assertFalse(deopted.contains("unrelatedMethod/0"));
    }

    @Test
    public void testDeoptExactMatchesAllOverloadsAndContinuesAfterFailure() {
        List<Executable> attempted = new ArrayList<>();
        int count = StartupDeopter.deoptExact(SampleFrameworkClass.class, "newApplication", exec -> {
            attempted.add(exec);
            if (attempted.size() == 1) {
                throw new RuntimeException("simulated deopt failure");
            }
            return true;
        });

        Assert.assertEquals(2, attempted.size());
        Assert.assertEquals(1, count);
    }

    @Test
    public void testNullAndEmptyInputsReturnZero() {
        Assert.assertEquals(0, StartupDeopter.deoptExact(null, "foo", exec -> true));
        Assert.assertEquals(0, StartupDeopter.deoptExact(SampleFrameworkClass.class, "", exec -> true));
        Assert.assertEquals(0, StartupDeopter.deoptPrefix(SampleFrameworkClass.class, "make", null));
    }
}
