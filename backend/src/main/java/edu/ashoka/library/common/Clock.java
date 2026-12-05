package edu.ashoka.library.common;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

public final class Clock {
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private Clock() {}
    public static LocalDateTime now() { return LocalDateTime.now(ZONE).withNano(0); }
    public static LocalDate today() { return LocalDate.now(ZONE); }
}
