package io.github.newbieking.accounting.core.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed configuration properties for all Universal Accounting Starter packs.
 */
@ConfigurationProperties(prefix = "accounting")
public class AccountingProperties {

    private String defaultCurrency = "CNY";
    private final PackToggle payment = new PackToggle();
    private final PackToggle writeoff = new PackToggle();
    private final PackToggle gl = new PackToggle();

    public String getDefaultCurrency() {
        return defaultCurrency;
    }

    public void setDefaultCurrency(String defaultCurrency) {
        this.defaultCurrency = defaultCurrency;
    }

    public PackToggle getPayment() {
        return payment;
    }

    public PackToggle getWriteoff() {
        return writeoff;
    }

    public PackToggle getGl() {
        return gl;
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
}
