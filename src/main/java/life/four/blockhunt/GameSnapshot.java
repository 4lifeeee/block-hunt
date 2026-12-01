package life.four.blockhunt;

import java.util.List;

public record GameSnapshot(
        String phase,
        long elapsedTicks,
        int countdown,
        List<String> goals,
        List<Boolean> ownGoals,
        List<PlayerRow> players,
        List<OnlineRow> online,
        String difficulty,
        boolean pvp,
        boolean compass,
        boolean organizer
) {
    public record PlayerRow(String uuid, String name, int progress, int wins, boolean connected) {}
    public record OnlineRow(String uuid, String name, boolean selected, int wins) {}
}
