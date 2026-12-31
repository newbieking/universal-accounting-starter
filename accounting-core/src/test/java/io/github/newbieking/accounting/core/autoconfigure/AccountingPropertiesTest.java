package io.github.newbieking.accounting.core.autoconfigure;

import io.github.newbieking.accounting.core.autoconfigure.AccountingProperties.ClearedBillRedPolicy;
import io.github.newbieking.accounting.core.autoconfigure.AccountingProperties.Preset;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountingPropertiesTest {

    @Test
    void resolvesDefaultsByBusinessPreset() {
        AccountingProperties props = new AccountingProperties();
        assertEquals(Preset.SAAS_BILLING, props.getPreset());
        assertEquals(ClearedBillRedPolicy.AUTO_REVERSE_ALLOCATION, props.resolveClearedBillRedPolicy());
        assertFalse(props.resolveEnforceCloseOutboxGate());

        props.setPreset(Preset.B2B_ERP);
        assertEquals(ClearedBillRedPolicy.REQUIRE_RESET_CLEARING, props.resolveClearedBillRedPolicy());
        assertTrue(props.resolveEnforceCloseOutboxGate());

        // Explicit override takes precedence over preset
        props.getWriteoff().setClearedBillRedPolicy(ClearedBillRedPolicy.AUTO_REVERSE_ALLOCATION);
        assertEquals(ClearedBillRedPolicy.AUTO_REVERSE_ALLOCATION, props.resolveClearedBillRedPolicy());
    }
}
