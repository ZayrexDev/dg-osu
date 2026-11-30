package xyz.zcraft.dg.osu.data;

public record EventData(
        int comboLoss,
        double ppLoss,
        int maxCombo,
        double maxPp
) {
}
