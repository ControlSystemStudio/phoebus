/*
 * Copyright (C) 2026 European Spallation Source ERIC.
 *
 */

package org.csstudio.javafx.rtplot.internal;

import javafx.util.Pair;
import org.csstudio.javafx.rtplot.TicksTestBase;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TimeTicksTest extends TicksTestBase {

    private Instant midnightYear2000 = Instant.now().atZone(ZoneOffset.UTC)
            .withYear(2000)
            .withMonth(1)
            .withDayOfMonth(1)
            .withHour(0)
            .withMinute(0)
            .withSecond(0)
            .withNano(0)
            .toInstant();

    @Test
    public void testTimeTicksConfig0(){

        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2050)
                .withMonth(1)
                .withDayOfMonth(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(10, majorTicks.size());
        assertEquals(40, minorTicks.size());

        assertEquals("2005", majorTicks.getFirst().getLabel());
        assertEquals("2010", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig1(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2025)
                .withMonth(1)
                .withDayOfMonth(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(12, majorTicks.size());
        assertEquals(63, minorTicks.size());

        assertEquals("2002", majorTicks.getFirst().getLabel());
        assertEquals("2004", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig2(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2015)
                .withMonth(1)
                .withDayOfMonth(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(15, majorTicks.size());
        assertEquals(75, minorTicks.size());

        assertEquals("2001", majorTicks.getFirst().getLabel());
        assertEquals("2002", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig3(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2003)
                .withMonth(1)
                .withDayOfMonth(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(6, majorTicks.size());
        assertEquals(30, minorTicks.size());

        assertEquals("2000-07", majorTicks.getFirst().getLabel());
        assertEquals("2001-01", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig4(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2002)
                .withMonth(1)
                .withDayOfMonth(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(8, majorTicks.size());
        assertEquals(16, minorTicks.size());

        assertEquals("2000-04", majorTicks.getFirst().getLabel());
        assertEquals("2000-07", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig5(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2001)
                .withMonth(1)
                .withDayOfMonth(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(6, majorTicks.size());
        assertEquals(18, minorTicks.size());

        assertEquals("2000-03", majorTicks.getFirst().getLabel());
        assertEquals("2000-05", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig6(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2000)
                .withMonth(9)
                .withDayOfMonth(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(8, majorTicks.size());
        assertEquals(0, minorTicks.size());

        assertEquals("2000-02-01", majorTicks.getFirst().getLabel());
        assertEquals("03-01", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig7(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2000)
                .withMonth(6)
                .withDayOfMonth(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(22, majorTicks.size());
        assertEquals(130, minorTicks.size());

        assertEquals("2000-01-03", majorTicks.getFirst().getLabel());
        assertEquals("01-10", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig8(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2000)
                .withMonth(1)
                .withDayOfMonth(15)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(7, majorTicks.size());
        assertEquals(7, minorTicks.size());

        assertEquals("2000-01-03", majorTicks.getFirst().getLabel());
        assertEquals("01-05", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig9(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2000)
                .withMonth(1)
                .withDayOfMonth(15)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(7, majorTicks.size());
        assertEquals(7, minorTicks.size());

        assertEquals("2000-01-03", majorTicks.getFirst().getLabel());
        assertEquals("01-05", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig10(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2000)
                .withMonth(1)
                .withDayOfMonth(5)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(8, majorTicks.size());
        assertEquals(40, minorTicks.size());

        assertEquals("12:00\n2000-01-01", majorTicks.getFirst().getLabel());
        assertEquals("00:00\n01-02", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig11(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2000)
                .withMonth(1)
                .withDayOfMonth(2)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(4, majorTicks.size());
        assertEquals(19, minorTicks.size());

        assertEquals("06:00\n2000-01-01", majorTicks.getFirst().getLabel());
        assertEquals("12:00\n01-01", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig12(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2000)
                .withMonth(1)
                .withDayOfMonth(1)
                .withHour(12)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(6, majorTicks.size());
        assertEquals(29, minorTicks.size());

        assertEquals("02:00\n2000-01-01", majorTicks.getFirst().getLabel());
        assertEquals("04:00", majorTicks.get(1).getLabel());
    }

    @Test
    public void testTimeTicksConfig12WithWideDisplay(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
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

        assertEquals(24, majorTicks.size());
        assertEquals(119, minorTicks.size());

        assertEquals("02:00\n2000-01-01", majorTicks.getFirst().getLabel());
        assertEquals("04:00", majorTicks.get(1).getLabel());
        // At midnight next day: also show date
        assertEquals("00:00\n01-02", majorTicks.get(11).getLabel());
    }

    @Test
    public void testTimeTicksConfig13(){
        Instant end = Instant.now().atZone(ZoneOffset.UTC)
                .withYear(2000)
                .withMonth(1)
                .withDayOfMonth(1)
                .withHour(6)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant();

        TimeTicks timeTicks = new TimeTicks();

        timeTicks.compute(midnightYear2000, end, gc, 1024);

        List<MajorTick<Instant>> majorTicks = timeTicks.getMajorTicks();
        List<MinorTick<Instant>> minorTicks = timeTicks.getMinorTicks();

        assertEquals(7, majorTicks.size());
        assertEquals(30, minorTicks.size());

        assertEquals("01:00\n2000-01-01", majorTicks.getFirst().getLabel());
        assertEquals("02:00", majorTicks.get(1).getLabel());
    }



}
