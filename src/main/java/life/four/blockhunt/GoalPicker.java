package life.four.blockhunt;

import java.util.*;

public final class GoalPicker {
    private GoalPicker() {}

    public static <T> List<T> pick(Difficulty difficulty, Map<Difficulty, List<T>> pools, Random random) {
        Objects.requireNonNull(difficulty);
        Objects.requireNonNull(pools);
        Objects.requireNonNull(random);
        LinkedHashSet<T> result = new LinkedHashSet<>();
        if (difficulty == Difficulty.MIXED) {
            for (Difficulty tier : List.of(Difficulty.EASY, Difficulty.NORMAL, Difficulty.HARD)) {
                List<T> candidates = new ArrayList<>(new LinkedHashSet<>(pools.getOrDefault(tier, List.of())));
                candidates.removeAll(result);
                if (candidates.isEmpty()) throw new IllegalArgumentException("Pool " + tier + " has no unique candidate");
                result.add(candidates.get(random.nextInt(candidates.size())));
            }
        } else {
            List<T> candidates = new ArrayList<>(new LinkedHashSet<>(pools.getOrDefault(difficulty, List.of())));
            if (candidates.size() < 3) throw new IllegalArgumentException("Pool " + difficulty + " needs 3 unique values");
            Collections.shuffle(candidates, random);
            result.addAll(candidates.subList(0, 3));
        }
        if (result.size() != 3) throw new IllegalStateException("Exactly three unique goals are required");
        return List.copyOf(result);
    }

    public static <T> List<T> pick(Difficulty difficulty, Map<Difficulty, List<T>> pools, Random random,
                                   Collection<T> previous) {
        List<T> chosen = new ArrayList<>(pick(difficulty, pools, random));
        if (previous.size() != chosen.size() || !previous.containsAll(chosen)) return List.copyOf(chosen);

        List<Difficulty> tiers = difficulty == Difficulty.MIXED
                ? List.of(Difficulty.EASY, Difficulty.NORMAL, Difficulty.HARD)
                : List.of(difficulty, difficulty, difficulty);
        List<Integer> slots = new ArrayList<>(List.of(0, 1, 2));
        Collections.shuffle(slots, random);
        for (int slot : slots) {
            List<T> alternatives = pools.get(tiers.get(slot)).stream().distinct()
                    .filter(candidate -> !previous.contains(candidate)).toList();
            if (!alternatives.isEmpty()) {
                chosen.set(slot, alternatives.get(random.nextInt(alternatives.size())));
                return List.copyOf(chosen);
            }
        }
        throw new IllegalArgumentException("No distinct set of goals is available");
    }
}
