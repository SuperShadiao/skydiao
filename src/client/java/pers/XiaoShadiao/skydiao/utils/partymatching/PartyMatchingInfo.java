package pers.XiaoShadiao.skydiao.utils.partymatching;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import pers.XiaoShadiao.skydiao.irc.XSDIRCConfig;
import pers.XiaoShadiao.skydiao.ircinner.api.v1.ChatPacket;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record PartyMatchingInfo(
        UUID partyMatchId,
        String partyTitle,
        String partyLeaderName,
        List<String> partyMemberNames,
        List<String> defaultConfirmedMemberNames,
        List<String> allowedIslandIDs,
        long durationMillsTime,
        long initMillsTime
) {

    public PartyMatchingInfo(
            UUID partyMatchId,
            String partyTitle,
            String partyLeaderName,
            List<String> partyMemberNames,
            List<String> defaultConfirmedMemberNames,
            List<String> allowedIslandIDs,
            long durationMillsTime
    ) {
        partyMemberNames = List.copyOf(partyMemberNames);
        allowedIslandIDs = List.copyOf(allowedIslandIDs);
        defaultConfirmedMemberNames = List.copyOf(defaultConfirmedMemberNames);
        Objects.requireNonNull(partyMemberNames);
        Objects.requireNonNull(allowedIslandIDs);
        Objects.requireNonNull(partyTitle);
        Objects.requireNonNull(partyLeaderName);
        Objects.requireNonNull(defaultConfirmedMemberNames);
        Objects.requireNonNull(partyMatchId);
        this(partyMatchId, partyTitle, partyLeaderName, partyMemberNames, defaultConfirmedMemberNames, allowedIslandIDs, durationMillsTime, System.currentTimeMillis());
    }

    public JsonObject toJson() {
        JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("partyMatchId", partyMatchId.toString());
        jsonObject.addProperty("partyTitle", partyTitle);
        jsonObject.addProperty("partyLeaderName", partyLeaderName);
        jsonObject.addProperty("durationMillsTime", durationMillsTime);
        JsonArray jsonArray = new JsonArray();
        for (String name : partyMemberNames) {
            jsonArray.add(name);
        }
        jsonObject.add("partyMemberNames", jsonArray);
        jsonArray = new JsonArray();
        for (String islandID : allowedIslandIDs) {
            jsonArray.add(islandID);
        }
        jsonObject.add("allowedIslandIDs", jsonArray);
        jsonArray = new JsonArray();
        for (String name : defaultConfirmedMemberNames) {
            jsonArray.add(name);
        }
        jsonObject.add("defaultConfirmedMemberNames", jsonArray);
        jsonObject.addProperty("initMillsTime", initMillsTime);
        return jsonObject;
    }

    public static PartyMatchingInfo fromJson(JsonObject jsonObject) {
        return new PartyMatchingInfo(
                UUID.fromString(jsonObject.get("partyMatchId").getAsString()),
                jsonObject.get("partyTitle").getAsString(),
                jsonObject.get("partyLeaderName").getAsString(),
                jsonObject.get("partyMemberNames").getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList(),
                jsonObject.get("defaultConfirmedMemberNames").getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList(),
                jsonObject.get("allowedIslandIDs").getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList(),
                jsonObject.get("durationMillsTime").getAsLong(),
                jsonObject.get("initMillsTime").getAsLong()
        );
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof PartyMatchingInfo info && partyMatchId.equals(info.partyMatchId);
    }

    @Override
    public int hashCode() {
        return partyMatchId.hashCode();
    }

    public void sendConfirmStatePacket(boolean accept) {
        ChatPacket chatPacket = new ChatPacket();
        chatPacket.packetType = "party_match_confirm";
        JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("op", accept);
        jsonObject.addProperty("id", partyMatchId().toString());
        chatPacket.message = jsonObject.toString();
        chatPacket.initSender();
        XSDIRCConfig.IRC.trySend(chatPacket, false);
    }

    public boolean isExpired() {
        return System.currentTimeMillis() > initMillsTime + durationMillsTime;
    }
}