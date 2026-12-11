/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ExtraTabTest {
    private static final int EXTRA = 40, FIXED = 20, WIDTH = 960, HEIGHT = 540;

    private static int[] names(int count, int width) {
        int[] widths = new int[count];
        Arrays.fill(widths, width);
        return widths;
    }

    private static int totalWidth(int[] names, ExtraTab.Fit fit) {
        int total = 50 + (fit.cols() - 1) * 5;
        for (int col = 0; col < fit.cols(); col++) total += ExtraTab.columnWidth(names, names.length, fit.rows(), col, EXTRA);
        return total;
    }

    @Test
    void smallListStaysAtMaxScale() {
        ExtraTab.Fit fit = ExtraTab.fit(names(5, 60), 5, EXTRA, FIXED, WIDTH, HEIGHT, 1);
        assertEquals(1, fit.scale());
        assertEquals(1, fit.cols());
    }

    @Test
    void largeListShrinksAndSpreadsUntilEveryoneFits() {
        int[] names = names(500, 60);
        ExtraTab.Fit fit = ExtraTab.fit(names, 500, EXTRA, FIXED, WIDTH, HEIGHT, 1);
        assertTrue(fit.scale() < 1);
        assertTrue(fit.cols() > 1);
        assertTrue(fit.cols() * fit.rows() >= 500);
        assertTrue(totalWidth(names, fit) * fit.scale() <= WIDTH + 0.01f);
        assertTrue((FIXED + fit.rows() * 9) * fit.scale() <= HEIGHT + 0.01f);
    }

    @Test
    void oneLongNameOnlyWidensItsOwnColumn() {
        int[] names = names(200, 60);
        names[0] = 300;
        ExtraTab.Fit fit = ExtraTab.fit(names, 200, EXTRA, FIXED, WIDTH, HEIGHT, 1);
        assertEquals(340, ExtraTab.columnWidth(names, 200, fit.rows(), 0, EXTRA));
        assertEquals(100, ExtraTab.columnWidth(names, 200, fit.rows(), 1, EXTRA));
    }

    @Test
    void neverShrinksBelowReadableMinimum() {
        assertEquals(0.25f, ExtraTab.fit(names(100_000, 60), 100_000, EXTRA, FIXED, WIDTH, HEIGHT, 1).scale());
    }
}
