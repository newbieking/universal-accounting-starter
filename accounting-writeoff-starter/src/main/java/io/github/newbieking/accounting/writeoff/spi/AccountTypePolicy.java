package io.github.newbieking.accounting.writeoff.spi;

import java.util.List;

/**
 * Multi-pocket account policy SPI.
 * Anti-cashout invariant: BONUS pockets are strictly non-withdrawable.
 */
public interface AccountTypePolicy {

    boolean isWithdrawable(String accountType);

    List<String> supportedAccountTypes();
}
