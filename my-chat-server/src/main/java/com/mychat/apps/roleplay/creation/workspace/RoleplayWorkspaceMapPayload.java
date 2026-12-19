package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** L1 Map 单块抽取结果；所有事实必须来自当前块文本。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoleplayWorkspaceMapPayload(
        String summary,
        List<MapCharacter> characters,
        List<MapEvent> events,
        List<MapWorldFact> worldFacts,
        List<MapRelation> relations,
        List<MapStageSignal> stageSignals,
        List<MapEvidence> evidence) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MapCharacter(String name, List<String> aliases, List<String> traits,
                               String state, Boolean firstAppearance) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MapEvent(String name, List<String> participants, String summary,
                           Boolean isTurningPoint) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MapWorldFact(String topic, String name, String content, List<String> keys) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MapRelation(String from, String to, String type, String status) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MapStageSignal(String label, String reason) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MapEvidence(String quote, String supports) {
    }
}
