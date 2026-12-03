package io.descoped.lds.core.txlog;

import io.descoped.lds.api.persistence.DocumentKey;
import io.descoped.lds.api.persistence.json.JsonTools;
import io.descoped.lds.core.saga.SagaInput;
import io.descoped.rawdata.api.RawdataIds;
import io.descoped.rawdata.api.RawdataMessage;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An entry of the transaction log is MessagePack. The file {@code message.msgpack.hex} holds the bytes that the
 * MessagePack library LDS used with Jackson 2 (org.msgpack 0.9.12) wrote for {@code message.json}, a message
 * with every kind of value: the format of the log stays what it was.
 */
class TxLogToolsTest {

    private static String resource(String name) throws IOException {
        try (InputStream in = TxLogToolsTest.class.getResourceAsStream("/txlog/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static byte[] messagePack() throws IOException {
        return HexFormat.of().parseHex(resource("message.msgpack.hex").replace("\n", ""));
    }

    @Test
    void aMessageIsWrittenAsTheSameBytesAsBefore() throws IOException {
        JsonNode message = JsonTools.toJsonNode(resource("message.json"));

        assertThat(TxLogTools.toBytes(message)).isEqualTo(messagePack());
    }

    @Test
    void theBytesWrittenBeforeAreReadAsTheMessage() throws IOException {
        JsonNode message = JsonTools.toJsonNode(resource("message.json"));

        assertThat(JsonTools.toJson(TxLogTools.toJson(messagePack()))).isEqualTo(JsonTools.toJson(message));
    }

    /**
     * The position of an entry names the entity, the id and the version to the microsecond: two versions of one document
     * within a millisecond have positions of their own, and the entry gives its version back with every digit.
     */
    @Test
    void anEntryHasTheVersionToTheMicrosecondInItsPosition() {
        ZonedDateTime version = ZonedDateTime.of(2026, 12, 3, 19, 0, 0, 600_000, ZoneId.of("Etc/UTC"));
        SagaInput input = new SagaInput(RawdataIds.generate(), "PUT", "schema", new DocumentKey("ns", "Person", "ola",
                version), null, null, JsonTools.mapper.createObjectNode().put("name", "Ola"));

        RawdataMessage entry = TxLogTools.sagaInputToTxEntry(input);

        assertThat(entry.position()).isEqualTo("Person/ola/2026-12-03T19:00:00.000600Z");
        assertThat(TxLogTools.txEntryToSagaInput(entry).version()).isEqualTo(version);
    }

    /**
     * The version in a position always has six digits after the second, so the positions of a document sort as its
     * versions do.
     */
    @Test
    void thePositionsOfADocumentSortAsItsVersions() {
        ZonedDateTime second = ZonedDateTime.of(2026, 12, 3, 19, 0, 0, 0, ZoneId.of("Etc/UTC"));
        List<String> positions = Stream.of(second, second.plusNanos(600_000), second.plusNanos(500_000_000),
                        second.plusSeconds(1))
                .map(version -> TxLogTools.sagaInputToTxEntry(new SagaInput(RawdataIds.generate(), "PUT", "schema",
                        new DocumentKey("ns", "Person", "ola", version), null, null,
                        JsonTools.mapper.createObjectNode())).position())
                .toList();

        assertThat(positions).isSorted().containsExactly(
                "Person/ola/2026-12-03T19:00:00.000000Z",
                "Person/ola/2026-12-03T19:00:00.000600Z",
                "Person/ola/2026-12-03T19:00:00.500000Z",
                "Person/ola/2026-12-03T19:00:01.000000Z");
    }

    @Test
    void aMessageIsTheSameAfterItIsWrittenAndRead() throws IOException {
        JsonNode message = JsonTools.toJsonNode(resource("message.json"));

        assertThat(JsonTools.toJson(TxLogTools.toJson(TxLogTools.toBytes(message)))).isEqualTo(JsonTools.toJson(message));
    }
}
