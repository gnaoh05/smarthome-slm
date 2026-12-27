package com.smarthome.slm.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public class SmartHomeDtos {

    public record VocalAcoustics(
            @NotBlank String pitch,
            @JsonProperty("pitch_variation") @NotBlank String pitchVariation,
            @NotBlank String energy,
            @JsonProperty("speaking_rate") @NotBlank String speakingRate,
            @NotBlank String timbre,
            @NotBlank String hesitation,
            @JsonProperty("non_verbal") @NotBlank String nonVerbal
    ) {}

    public record DeviceSnapshot(
            @NotBlank String room,
            @NotBlank String device,
            @NotBlank String state
    ) {}

    public record SmartHomeAction(
            @NotBlank String room,
            @NotBlank String device,
            @NotBlank String state
    ) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record SmartHomeInput(
            @NotBlank String time,
            @NotBlank String location,
            @NotBlank String presence,
            @JsonProperty("active_devices") @NotNull List<String> activeDevices,
            @JsonProperty("environment_sound") @NotBlank String environmentSound,
            @NotBlank String utterance,
            @JsonProperty("vocal_acoustics") @Valid VocalAcoustics vocalAcoustics,
            @JsonProperty("device_states") List<@Valid DeviceSnapshot> deviceStates
    ) {
        public SmartHomeInput(String time, String location, String presence, List<String> activeDevices,
                              String environmentSound, String utterance, VocalAcoustics vocalAcoustics) {
            this(time, location, presence, activeDevices, environmentSound, utterance, vocalAcoustics, List.of());
        }
    }

    public record ArousalValence(
            @NotBlank String arousal,
            @NotBlank String valence
    ) {}

    public record SmartHomeOutput(
            @JsonProperty("user_state") @NotBlank String userState,
            @JsonProperty("context_label") @NotBlank String contextLabel,
            @JsonProperty("arousal_valence") @NotNull ArousalValence arousalValence,
            @NotBlank String reason,
            @JsonProperty("smarthome_suggestion") @NotBlank String smarthomeSuggestion,
            List<@Valid SmartHomeAction> actions,
            @JsonProperty("guardrail_notes") List<String> guardrailNotes
    ) {
        public SmartHomeOutput(String userState, String contextLabel, ArousalValence arousalValence,
                               String reason, String smarthomeSuggestion) {
            this(userState, contextLabel, arousalValence, reason, smarthomeSuggestion, List.of(), List.of());
        }
    }

    public record InferRequest(
            @NotNull @Valid SmartHomeInput input,
            String model
    ) {}

    public record InferResponse(
            boolean ok,
            String model,
            SmartHomeInput input,
            SmartHomeOutput result,
            @JsonProperty("latency_ms") double latencyMs,
            @JsonProperty("tokens_per_sec") double tokensPerSec,
        int attempts,
        @JsonProperty("action_source") String actionSource
    ) {}

    public record PresetScenario(
            String title,
            String badge,
            SmartHomeInput input
    ) {}

    public record MqttCommand(
            @NotBlank String room,
            @NotBlank String device,
            @NotBlank String state
    ) {}

    public record MqttPublishRequest(
            @NotBlank String room,
            @NotBlank String device,
            @NotBlank String state,
            String source
    ) {}

    public record MqttCommandsRequest(
            @NotEmpty List<@Valid MqttCommand> commands,
            String source,
            String utterance,
            @JsonProperty("user_state") String userState,
            @JsonProperty("context_label") String contextLabel
    ) {}
}
