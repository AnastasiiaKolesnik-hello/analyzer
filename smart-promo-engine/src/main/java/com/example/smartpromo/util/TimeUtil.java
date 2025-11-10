package com.example.smartpromo.util;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;

public final class TimeUtil {

    private static final ZoneId UTC = ZoneOffset.UTC;

    private TimeUtil() {
    }

    public static LocalDate toUtcDate(Instant instant) {
        return instant.atZone(UTC).toLocalDate();
    }

    public static Instant nextWeekdayAt(Instant reference, DayOfWeek target, int hour) {
        LocalDate refDate = toUtcDate(reference);
        int daysDiff = (target.getValue() - refDate.getDayOfWeek().getValue() + 7) % 7;
        if (daysDiff == 0) {
            ZonedDateTime candidate = ZonedDateTime.of(refDate, java.time.LocalTime.of(hour, 0), UTC);
            if (!candidate.isAfter(reference.atZone(UTC))) {
                daysDiff = 7;
            }
        }
        LocalDate resultDate = refDate.plusDays(daysDiff);
        return resultDate.atTime(hour, 0).atZone(UTC).toInstant();
    }

    public static Instant tomorrowAt(Instant reference, int hour) {
        LocalDate tomorrow = toUtcDate(reference).plusDays(1);
        return tomorrow.atTime(hour, 0).atZone(UTC).toInstant();
    }

    public static Instant sameDayAtOrNext(Instant reference, int hour) {
        ZonedDateTime refDateTime = reference.atZone(UTC);
        ZonedDateTime candidate = refDateTime.toLocalDate().atTime(hour, 0).atZone(UTC);
        if (candidate.isAfter(refDateTime)) {
            return candidate.toInstant();
        }
        return refDateTime.toLocalDate().plusDays(1).atTime(hour, 0).atZone(UTC).toInstant();
    }

    public static Instant weekDayAt(Instant reference, DayOfWeek day, int hour) {
        ZonedDateTime zdt = reference.atZone(UTC);
        ZonedDateTime monday = zdt.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .withHour(0)
            .withMinute(0)
            .withSecond(0)
            .withNano(0);
        int offset = day.getValue() - DayOfWeek.MONDAY.getValue();
        ZonedDateTime target = monday.plusDays(Math.max(offset, 0L))
            .withHour(hour)
            .withMinute(0)
            .withSecond(0)
            .withNano(0);
        return target.toInstant();
    }
}

