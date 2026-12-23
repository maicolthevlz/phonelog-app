package com.phonelog.core.expansion;

import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class RiskEngineTest {
    private final RiskEngine engine = new RiskEngine();
    @Test void emptySignalsNeverMeanSafe() {
        var r = engine.assess(Set.of(), null, false);
        assertEquals(0, r.score()); assertTrue(r.uncertainty().contains("no significa segura"));
    }
    @Test void oneSensitivePermissionIsNotMalware() {
        assertEquals(0, engine.assess(Set.of("android.permission.RECORD_AUDIO"), "com.android.vending", false).score());
    }
    @Test void pairsAreExplainableAndDoNotClaimDetection() {
        var r = engine.assess(Set.of("android.permission.RECORD_AUDIO", "android.permission.ACCESS_FINE_LOCATION"), null, false);
        assertEquals("MIC_LOCATION", r.evidence().get(0).rule()); assertEquals("revisar", r.level());
    }
    @Test void alternateInstallerIsAWeakSignal() {
        var r = engine.assess(Set.of(), "com.example.installer", false);
        assertEquals(1, r.score()); assertTrue(r.evidence().get(0).detail().contains("No demuestra"));
    }
    @Test void signatureDiscontinuityRequiresReviewWithoutMalwareClaim() {
        var r = engine.assess(Set.of(), null, true);
        assertEquals("revisión prioritaria", r.level()); assertEquals("SIGNER_CHANGED", r.evidence().get(0).rule());
    }
    @Test void rulesCanBeExtendedWithoutChangingTheEvaluator() {
        var rules = new java.util.ArrayList<>(RiskEngine.defaultRules());
        rules.add(f -> java.util.Optional.of(new RiskEngine.Evidence("CUSTOM", "Explicit test evidence", 1)));
        assertEquals("CUSTOM", new RiskEngine(rules).assess(Set.of(), null, false).evidence().get(0).rule());
    }
    private static RiskEngine.Facts facts(Set<String> granted, boolean system, RiskEngine.Origin origin, boolean accessibility, boolean overlay, int sdk) {
        return new RiskEngine.Facts(granted, null, false, system, origin, accessibility, false, false, overlay, false, sdk, Set.of());
    }
    private static Set<String> rules(RiskEngine.Assessment a) {
        return a.evidence().stream().map(RiskEngine.Evidence::rule).collect(java.util.stream.Collectors.toSet());
    }
    @Test void preinstalledAppsAreNotFlaggedForFactoryPermissions() {
        var granted = Set.of("android.permission.READ_SMS", "android.permission.RECEIVE_SMS", "android.permission.RECORD_AUDIO", "android.permission.ACCESS_FINE_LOCATION");
        var r = engine.assess(facts(granted, true, RiskEngine.Origin.UNKNOWN, true, true, 22));
        assertEquals(0, r.score()); assertTrue(r.uncertainty().contains("preinstalada"));
    }
    @Test void accessibilityAloneIsAReviewNotAPriority() {
        var r = engine.assess(facts(Set.of(), false, RiskEngine.Origin.STORE, true, false, 35));
        assertEquals(Set.of("ACCESSIBILITY_ACTIVE"), rules(r)); assertEquals("revisar", r.level());
        assertEquals(RiskEngine.Action.ACCESSIBILITY, r.evidence().get(0).action());
    }
    @Test void sideloadedWithAccessibilityAndOverlayIsPriorityAndExplainsItself() {
        var r = engine.assess(facts(Set.of(), false, RiskEngine.Origin.FILE, true, true, 35));
        assertEquals(Set.of("ACCESSIBILITY_ACTIVE", "OVERLAY_ACCESSIBILITY", "INSTALLER_OTHER", "OUTSIDE_STORE_POWER"), rules(r));
        assertEquals("revisión prioritaria", r.level());
        r.evidence().forEach(e -> { assertFalse(e.recommendation().isBlank()); assertFalse(e.detail().toLowerCase().contains("malware")); });
    }
    @Test void knownStoresAndUnknownOriginsAreNotSignals() {
        assertEquals(0, engine.assess(Set.of(), "com.xiaomi.mipicks", false).score());
        assertEquals(0, engine.assess(facts(Set.of(), false, RiskEngine.Origin.UNKNOWN, false, false, 0)).score());
    }
    @Test void oldTargetAndNewPermissionsAreExplained() {
        assertEquals(Set.of("OLD_PERMISSIONS"), rules(engine.assess(facts(Set.of(), false, RiskEngine.Origin.STORE, false, false, 22))));
        var gained = new RiskEngine.Facts(Set.of(), null, false, false, RiskEngine.Origin.STORE, false, false, false, false, false, 35, Set.of("android.permission.CAMERA"));
        assertTrue(engine.assess(gained).evidence().get(0).detail().contains("CAMERA"));
    }
}
