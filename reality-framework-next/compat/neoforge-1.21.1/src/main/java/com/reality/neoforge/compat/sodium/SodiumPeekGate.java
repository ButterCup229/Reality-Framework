package com.reality.neoforge.compat.sodium;

/** Default-on for audited versions, checked before optional mixins are loaded. */
public final class SodiumPeekGate {
    private SodiumPeekGate() {}

    /** Legacy property names remain available as explicit troubleshooting opt-outs. */
    public static boolean hooksRequested() {
        return enabledByDefault(System.getProperty("reality.sodiumPeekPrototype"));
    }
    public static boolean windowRequested() {
        return windowRequested(System.getProperty("reality.sodiumPeekPrototype"), System.getProperty("reality.sodiumPeekWindow"));
    }
    static boolean windowRequested(String hooks, String window) {
        return enabledByDefault(hooks) && enabledByDefault(window);
    }
    static boolean enabledByDefault(String value) {
        return value == null || Boolean.parseBoolean(value);
    }

    public static boolean supports(boolean requested, String minecraft, String sodium, boolean shadersInstalled) {
        return supports(requested,minecraft,sodium,shadersInstalled?"unknown":"",false);
    }
    public static boolean supports(boolean requested,String minecraft,String sodium,String iris,boolean oculus) {
        return requested && "1.21.1".equals(minecraft) && "0.8.13+mc1.21.1".equals(sodium)
                && !oculus && ("".equals(iris)||"1.8.14-beta.1+mc1.21.1".equals(iris));
    }
}
