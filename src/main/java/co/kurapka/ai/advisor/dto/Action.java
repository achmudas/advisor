package co.kurapka.ai.advisor.dto;

import co.kurapka.ai.advisor.protondb.dto.ProtonDbTier;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

public enum Action {
    BUY,
    WAIT,
    SKIP;

    @JsonValue
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    @JsonCreator
    public static Action fromValue(String value) {
        if (value == null) {
            return null;
        }
        for (Action action : values()) {
            if (action.name().equalsIgnoreCase(value.trim())) {
                return action;
            }
        }
        return SKIP;
    }
}
