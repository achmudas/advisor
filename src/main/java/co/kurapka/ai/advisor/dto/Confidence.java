package co.kurapka.ai.advisor.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

public enum Confidence {
    HIGH,
    MEDIUM,
    LOW;

    @JsonValue
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    @JsonCreator
    public static Confidence fromValue(String value) {
        if (value == null) {
            return null;
        }
        for (Confidence confidence : values()) {
            if (confidence.name().equalsIgnoreCase(value.trim())) {
                return confidence;
            }
        }
        return LOW;
    }
}
