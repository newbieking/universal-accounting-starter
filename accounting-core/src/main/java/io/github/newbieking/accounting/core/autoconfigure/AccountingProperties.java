package io.github.newbieking.accounting.core.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed configuration properties for all Universal Accounting Starter packs.
 */
@ConfigurationProperties(prefix = "accounting")
public class AccountingProperties {

    public enum Preset {
        CUSTOM,
        C_END_INSTANT,
        SAAS_BILLING,
        B2B_ERP
    }

    public enum ClearedBillRedPolicy {
        AUTO_REVERSE_ALLOCATION,
        REQUIRE_RESET_CLEARING
    }

    private String defaultCurrency = "CNY";
    private Preset preset = Preset.SAAS_BILLING;
    private final PackToggle payment = new PackToggle();
    private final WriteoffProperties writeoff = new WriteoffProperties();
    private final GlProperties gl = new GlProperties();

    public String getDefaultCurrency() {
        return defaultCurrency;
    }

    public void setDefaultCurrency(String defaultCurrency) {
        this.defaultCurrency = defaultCurrency;
    }

    public Preset getPreset() {
        return preset;
    }

    public void setPreset(Preset preset) {
        this.preset = preset == null ? Preset.SAAS_BILLING : preset;
    }

    public PackToggle getPayment() {
        return payment;
    }

    public WriteoffProperties getWriteoff() {
        return writeoff;
    }

    public GlProperties getGl() {
        return gl;
    }

    public ClearedBillRedPolicy resolveClearedBillRedPolicy() {
        if (writeoff.getClearedBillRedPolicy() != null) {
            return writeoff.getClearedBillRedPolicy();
        }
        return preset == Preset.B2B_ERP
                ? ClearedBillRedPolicy.REQUIRE_RESET_CLEARING
                : ClearedBillRedPolicy.AUTO_REVERSE_ALLOCATION;
    }

    public boolean resolveEnforceCloseOutboxGate() {
        if (gl.getEnforceCloseOutboxGate() != null) {
            return gl.getEnforceCloseOutboxGate();
        }
        return preset == Preset.B2B_ERP;
    }

    public static class PackToggle {
        private boolean enabled = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }

    public static class WriteoffProperties extends PackToggle {
        private ClearedBillRedPolicy clearedBillRedPolicy;

        public ClearedBillRedPolicy getClearedBillRedPolicy() {
            return clearedBillRedPolicy;
        }

        public void setClearedBillRedPolicy(ClearedBillRedPolicy clearedBillRedPolicy) {
            this.clearedBillRedPolicy = clearedBillRedPolicy;
        }
    }

    public static class GlProperties extends PackToggle {
        private String ruleSource = "JAVA"; // JAVA | DB
        private Boolean enforceCloseOutboxGate;

        public String getRuleSource() {
            return ruleSource;
        }

        public void setRuleSource(String ruleSource) {
            this.ruleSource = ruleSource;
        }

        public Boolean getEnforceCloseOutboxGate() {
            return enforceCloseOutboxGate;
        }

        public boolean isEnforceCloseOutboxGate() {
            return Boolean.TRUE.equals(enforceCloseOutboxGate);
        }

        public void setEnforceCloseOutboxGate(Boolean enforceCloseOutboxGate) {
            this.enforceCloseOutboxGate = enforceCloseOutboxGate;
        }
    }
}
