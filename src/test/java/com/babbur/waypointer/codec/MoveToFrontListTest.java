package com.babbur.waypointer.codec;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MoveToFrontListTest {

    @Test
    void matchesAnArrayListUsedAsAMoveToFrontList() {
        Random random = new Random(0x5EED);
        List<Integer> start = new ArrayList<>();
        for (int i = 0; i < 40; i++) start.add(i);
        List<Integer> reference = new ArrayList<>(start);
        MoveToFrontList<Integer> list = new MoveToFrontList<>(start);
        int next = start.size();
        for (int step = 0; step < 5_000; step++) {
            if (random.nextInt(4) == 0) {
                reference.addFirst(next);
                list.pushFront(next);
                next++;
            } else {
                int rank = random.nextInt(reference.size());
                int expected = reference.remove(rank);
                reference.addFirst(expected);
                assertEquals(expected, list.moveToFront(rank));
            }
            int probe = random.nextInt(next + 5);
            assertEquals(reference.indexOf(probe), list.indexOf(probe));
            assertEquals(reference.size(), list.size());
        }
        assertEquals(reference.toString(), list.toString());
    }
}
