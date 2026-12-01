package life.four.blockhunt;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class GoalPickerTest {
    private final Map<Difficulty, List<String>> pools = pools();

    @Test
    void everyRegularSelectionHasExactlyThreeUniqueGoals() {
        for (Difficulty difficulty : List.of(Difficulty.EASY, Difficulty.NORMAL, Difficulty.HARD, Difficulty.EXTREME)) {
            for (int seed = 0; seed < 1_000; seed++) {
                List<String> result = GoalPicker.pick(difficulty, pools, new Random(seed));
                assertEquals(3, result.size());
                assertEquals(3, new HashSet<>(result).size());
                assertTrue(pools.get(difficulty).containsAll(result));
            }
        }
    }

    @Test
    void mixedAlwaysContainsOneGoalFromEachRequiredTier() {
        for (int seed = 0; seed < 1_000; seed++) {
            List<String> result = GoalPicker.pick(Difficulty.MIXED, pools, new Random(seed));
            assertEquals(1, result.stream().filter(pools.get(Difficulty.EASY)::contains).count());
            assertEquals(1, result.stream().filter(pools.get(Difficulty.NORMAL)::contains).count());
            assertEquals(1, result.stream().filter(pools.get(Difficulty.HARD)::contains).count());
        }
    }

    @Test
    void duplicatesInsideConfigCannotBecomeDuplicateGoals() {
        Map<Difficulty, List<String>> duplicated = new EnumMap<>(pools);
        duplicated.put(Difficulty.NORMAL, List.of("iron", "iron", "gold", "bucket"));
        List<String> result = GoalPicker.pick(Difficulty.NORMAL, duplicated, new Random(1));
        assertEquals(3, new HashSet<>(result).size());
    }

    @Test
    void invalidPoolFailsFast() {
        Map<Difficulty, List<String>> invalid = new EnumMap<>(pools);
        invalid.put(Difficulty.HARD, List.of("only", "two"));
        assertThrows(IllegalArgumentException.class, () -> GoalPicker.pick(Difficulty.HARD, invalid, new Random(1)));
    }

    @Test
    void rematchNeverRepeatsThePreviousSet() {
        for (Difficulty difficulty : Difficulty.values()) {
            for (int seed = 0; seed < 200; seed++) {
                List<String> previous = GoalPicker.pick(difficulty, pools, new Random(seed));
                List<String> rematch = GoalPicker.pick(difficulty, pools, new Random(seed), previous.reversed());
                assertNotEquals(new HashSet<>(previous), new HashSet<>(rematch));
                assertEquals(3, new HashSet<>(rematch).size());
                if (difficulty == Difficulty.MIXED) {
                    assertTrue(pools.get(Difficulty.EASY).contains(rematch.get(0)));
                    assertTrue(pools.get(Difficulty.NORMAL).contains(rematch.get(1)));
                    assertTrue(pools.get(Difficulty.HARD).contains(rematch.get(2)));
                }
            }
        }
    }

    @Test
    void rematchReportsWhenThereIsNoAlternativeSet() {
        Map<Difficulty, List<String>> minimal = new EnumMap<>(pools);
        List<String> all = List.of("iron", "gold", "bucket");
        minimal.put(Difficulty.NORMAL, all);
        assertThrows(IllegalArgumentException.class, () -> GoalPicker.pick(Difficulty.NORMAL, minimal, new Random(1), all));
    }

    private static Map<Difficulty, List<String>> pools() {
        EnumMap<Difficulty, List<String>> map = new EnumMap<>(Difficulty.class);
        map.put(Difficulty.EASY, List.of("dirt", "sand", "glass", "torch"));
        map.put(Difficulty.NORMAL, List.of("iron", "gold", "bucket", "shield"));
        map.put(Difficulty.HARD, List.of("diamond", "obsidian", "pearl", "blaze"));
        map.put(Difficulty.EXTREME, List.of("netherite", "elytra", "star", "egg"));
        return map;
    }
}
