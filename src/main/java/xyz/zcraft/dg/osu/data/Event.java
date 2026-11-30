package xyz.zcraft.dg.osu.data;

import com.google.gson.annotations.SerializedName;

public record Event(
        @SerializedName("t") String eventSource,
        @SerializedName("e") String eventType,
        @SerializedName("d") EventData eventData
) {
    public static Event create(EventType eventType, EventData eventData) {
        return new Event("osu-v1", eventType.name().toLowerCase(), eventData);
    }
}