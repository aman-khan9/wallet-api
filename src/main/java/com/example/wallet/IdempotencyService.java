package com.example.wallet;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class IdempotencyService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;
    private final ObjectWriter sortedJson;

    IdempotencyService(JdbcTemplate jdbc, TransactionTemplate transaction, ObjectMapper json) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.json = json;
        this.sortedJson = json.writer().with(JsonNodeFeature.WRITE_PROPERTIES_SORTED);
    }

    ResponseEntity<?> execute(String key, String path, JsonNode request, Supplier<?> operation) {
        if (key == null) {
            return ResponseEntity.ok(operation.get());
        }
        if (key.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must not be blank");
        }

        String hash = requestHash(path, sortedBody(request));
        StoredResponse response;
        try {
            response = transaction.execute(status -> {
                // Insert before touching accounts so the primary key serializes requests with the same key.
                jdbc.update("""
                        INSERT INTO idempotency_key ("key", request_hash, status_code, response_body)
                        VALUES (?, ?, 0, '')
                        """, key, hash);
                String body = json.valueToTree(operation.get()).toString();
                int statusCode = HttpStatus.OK.value();
                jdbc.update("""
                        UPDATE idempotency_key SET status_code = ?, response_body = ? WHERE "key" = ?
                        """, statusCode, body, key);
                return new StoredResponse(hash, statusCode, body);
            });
        } catch (DuplicateKeyException duplicate) {
            // The failed reservation has rolled back before reading the committed response.
            response = jdbc.queryForObject("""
                    SELECT request_hash, status_code, response_body FROM idempotency_key WHERE "key" = ?
                    """, (row, index) -> new StoredResponse(
                    row.getString("request_hash"), row.getInt("status_code"), row.getString("response_body")), key);
        }
        // Existing rows used the original field order when computing the hash.
        if (!hash.equals(response.requestHash()) && !requestHash(path, request.toString()).equals(response.requestHash())) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Idempotency key was already used for a different request");
        }
        return ResponseEntity.status(response.statusCode()).contentType(MediaType.APPLICATION_JSON)
                .body(response.body());
    }

    private String sortedBody(JsonNode body) {
        try {
            return sortedJson.writeValueAsString(body);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize the request for hashing", exception);
        }
    }

    private String requestHash(String path, String body) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((path + "\n" + body).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private record StoredResponse(String requestHash, int statusCode, String body) {}
}
