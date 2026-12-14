/*
 * Copyright (C) 2026 European Spallation Source ERIC.
 *
 */

package org.csstudio.javafx.rtplot.internal;

import org.csstudio.javafx.rtplot.TicksTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

public class TimeTicksTest extends TicksTestBase {

    private final ZoneId zoneId = ZoneId.systemDefault();

    private final Instant midnightYear2000 = Instant.now().atZone(zoneId)
            .withYear(2000)
            .withMonth(1)
            .withDayOfMonth(1)
            .withHour(0)
            .withMinute(0)
            .withSecond(0)
            .withNano(0)
            .toInstant();

    @EnabledOnOs(OS.LINUX)
    @ParameterizedTest
    @MethodSource("fixedStartDateParameterProvider")
    public void testWithFixedStart(int endYear,
                                   int endMonth,
                                   int endDay,
                                   int endHour,
                                   int expectedMajor,
                                   int expectedMinor,
                                   String expectedFirst,
                                   String expectedNext){
        Instant end = Instant.now().atZone(zoneId)
                .withYear(endYear)
                .withMonth(endMonth)
                .withDayOfMonth(endDay)
                .withHour(endHour)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(expectedMajor, majorTicks.size());
        assertEquals(expectedMinor, minorTicks.size());

        assertEquals(expectedFirst, majorTicks.getFirst().getLabel());
        assertEquals(expectedNext, majorTicks.get(1).getLabel());

    }

    @EnabledOnOs(OS.LINUX)
    @ParameterizedTest
    @MethodSource("variableStartDateParameterProvider")
    public void testWithVariableStart(int startHour,
                                      int startMinute,
                                      int startSecond,
                                      int startNano,
                                      int endHour,
                                      int endMinute,
                                      int endSecond,
                                      int endNano,
                                      int expectedMajor,
                                      int expectedMinor,
                                      String expectedFirst,
                                      String expectedNext,
                                      String expectedAtMidnight,
                                      int expectedAtMidnightIndex){

        Instant start = Instant.now().atZone(zoneId)
                .withYear(2000)
                .withMonth(1)
                .withDayOfMonth(1)
                .withHour(startHour)
                .withMinute(startMinute)
                .withSecond(startSecond)
                .withNano(startNano)
                .toInstant();

        Instant end = Instant.now().atZone(zoneId)
                .withYear(2000)
                .withMonth(1)
                .withDayOfMonth(2)
                .withHour(endHour)
                .withMinute(endMinute)
                .withSecond(endSecond)
                .withNano(endNano)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(start, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(expectedMajor, majorTicks.size());
        assertEquals(expectedMinor, minorTicks.size());

        assertEquals(expectedFirst, majorTicks.getFirst().getLabel());
        assertEquals(expectedNext, majorTicks.get(1).getLabel());
        assertEquals(expectedAtMidnight, majorTicks.get(expectedAtMidnightIndex).getLabel());

    }

    private static Stream<Arguments> fixedStartDateParameterProvider(){
        return Stream.of(
                Arguments.of(2100, 1, 1, 0, 21, 80, "2000", "2005"),
                Arguments.of(2025, 1, 1, 0, 13, 63, "2000", "2002"),
                Arguments.of(2015, 1, 1, 0, 16, 75, "2000", "2001"),
                Arguments.of(2003, 1, 1, 0, 7, 30, "2000-01", "2000-07"),
                Arguments.of(2002, 1, 1, 0, 9, 16, "2000-01", "2000-04"),
                Arguments.of(2001, 1, 1, 0, 7, 18, "2000-01", "2000-03"),
                Arguments.of(2000, 9, 1, 0, 9, 0, "2000-01-01", "02-01"),
                Arguments.of(2000, 6, 1, 0, 22, 129, "2000-01-03", "01-10"),
                Arguments.of(2000, 1, 15, 0, 8, 7, "2000-01-01", "01-03"),
                Arguments.of(2000, 1, 10, 0, 10, 9, "2000-01-01", "01-02"),
                Arguments.of(2000, 1, 5, 0, 9, 40, "00:00\n2000-01-01", "12:00\n01-01"),
                Arguments.of(2000, 1, 2, 0, 5, 20, "00:00\n2000-01-01", "06:00\n01-01"),
                Arguments.of(2000, 1, 1, 12, 7, 30, "00:00\n2000-01-01", "02:00")
        );
    }

    private static Stream<Arguments> variableStartDateParameterProvider(){
        return Stream.of(
                Arguments.of(21, 0, 0, 0, 3, 0, 0, 0, 13, 24, "21:00\n2000-01-01", "21:30", "00:00\n01-02", 6),
                Arguments.of(23, 0, 0, 0, 1, 0, 0, 0, 13, 48, "23:00\n2000-01-01", "23:10", "00:00\n01-02", 6),
                Arguments.of(23, 30, 0, 0, 0, 30, 0, 0, 13, 48, "23:30\n2000-01-01", "23:35", "00:00\n01-02", 6),
                Arguments.of(23, 50, 0, 0, 0, 10, 0, 0, 11, 50, "23:50\n2000-01-01", "23:52", "00:00\n01-02", 5),
                Arguments.of(23, 55, 0, 0, 0, 5, 0, 0, 11, 50, "23:55\n2000-01-01", "23:56", "00:00\n01-02", 5),
                Arguments.of(23, 58, 0, 0, 0, 2, 0, 0, 9, 16, "23:58:00\n2000-01-01", "23:58:30", "00:00:00\n01-02", 4),
                Arguments.of(23, 59, 0, 0, 0, 1, 0, 0, 13, 48, "23:59:00\n2000-01-01", "23:59:10", "00:00:00\n01-02", 6),
                Arguments.of(23, 59, 30, 0, 0, 0, 30, 0, 13, 48, "23:59:30\n2000-01-01", "23:59:35", "00:00:00\n01-02", 6),
                Arguments.of(23, 59, 50, 0, 0, 0, 10, 0, 11, 10, "23:59:50\n2000-01-01", "23:59:52", "00:00:00\n01-02", 5),
                Arguments.of(23, 59, 55, 0, 0, 0, 5, 0, 11, 40, "23:59:55\n2000-01-01", "23:59:56", "00:00:00\n01-02", 5),
                Arguments.of(23, 59, 57, 0, 0, 0, 3, 0, 13, 48, "23:59:57.000\n2000-01-01", "59:57.500", "00:00:00.000\n01-02", 6),
                Arguments.of(23, 59, 59, 0, 0, 0, 1, 0, 11, 10, "23:59:59.000\n2000-01-01", "59:59.200", "00:00:00.000\n01-02", 5),
                Arguments.of(23, 59, 59, 500000000, 0, 0, 0, 500000000, 11, 40, "23:59:59.500\n2000-01-01", "59:59.600", "00:00:00.000\n01-02", 5),
                Arguments.of(23, 59, 59, 800000000, 0, 0, 0, 200000000, 9, 32, "23:59:59.800\n2000-01-01", "59:59.850", "00:00:00.000\n01-02", 4),
                Arguments.of(23, 59, 59, 900000000, 0, 0, 0, 100000000, 11, 10, "23:59:59.900\n2000-01-01", "59:59.920", "00:00:00.000\n01-02", 5),
                Arguments.of(23, 59, 59, 950000000, 0, 0, 0, 50000000, 11, 40, "23:59:59.950\n2000-01-01", "59:59.960", "00:00:00.000\n01-02", 5),
                Arguments.of(23, 59, 59, 970000000, 0, 0, 0, 30000000, 13, 48, "23:59:59.970\n2000-01-01", "59:59.975", "00:00:00.000\n01-02", 6),
                Arguments.of(23, 59, 59, 990000000, 0, 0, 0, 10000000, 11, 10, "23:59:59.990\n2000-01-01", "59:59.992", "00:00:00.000\n01-02", 5)
        );
    }

    @Test
    public void testTimeTicksConfig12WithWideDisplay(){
        Instant end = Instant.now().atZone(zoneId)
                .withYear(2000)
                .withMonth(1)
                .withDayOfMonth(3)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 4096);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(25, majorTicks.size());
        assertEquals(120, minorTicks.size());

        assertEquals("00:00\n2000-01-01", majorTicks.getFirst().getLabel());
        assertEquals("02:00", majorTicks.get(1).getLabel());
        // At midnight next day: also show date
        assertEquals("00:00\n01-02", majorTicks.get(12).getLabel());
    }
}
