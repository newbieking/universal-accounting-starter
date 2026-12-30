package io.github.newbieking.accounting.core.internal;

import io.github.newbieking.accounting.core.spi.DocumentNoGenerator;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

public class DefaultDocumentNoGenerator implements DocumentNoGenerator {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Override
    public String nextNo(String tenantId, String prefix) {
        String ts = OffsetDateTime.now(ZoneOffset.UTC).format(TS_FMT);
        int rand = ThreadLocalRandom.current().nextInt(1000, 10000);
        return prefix + "-" + ts + "-" + rand;
    }
}
