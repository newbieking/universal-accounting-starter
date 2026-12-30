package io.github.newbieking.accounting.core.autoconfigure;

import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.util.ArrayList;
import java.util.List;

/**
 * Discovers classpath Flyway migration locations for whichever accounting packs are present.
 * Host apps can append these locations to their Flyway configuration without version collisions
 * (Pack 0: V100+, Pack 1: V200+, Pack 2: V300+, Pack 3: V400+).
 */
public final class AccountingMigrationLocations {

    public static final String CORE = "classpath:db/migration/accounting_core";
    public static final String PAYMENT = "classpath:db/migration/accounting_payment";
    public static final String WRITEOFF = "classpath:db/migration/accounting_writeoff";
    public static final String GL = "classpath:db/migration/accounting_gl";

    private AccountingMigrationLocations() {}

    public static List<String> discoverPresentLocations() {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        List<String> candidates = List.of(CORE, PAYMENT, WRITEOFF, GL);
        List<String> present = new ArrayList<>();
        for (String loc : candidates) {
            try {
                if (resolver.getResources(loc + "/*.sql").length > 0) {
                    present.add(loc);
                }
            } catch (Exception ignored) {
                // Pack not on classpath
            }
        }
        return List.copyOf(present);
    }
}
