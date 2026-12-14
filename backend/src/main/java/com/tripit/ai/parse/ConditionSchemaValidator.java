package com.tripit.ai.parse;

import tools.jackson.databind.JsonNode;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * LLM 출력의 1단계 검증: JSON 스키마 (타입, 필수 키, 허용값).
 * 같은 스키마 파일을 프롬프트의 {jsonSchema} 자리에도 넣어 출력 형식과 검증 기준을 하나로 맞춘다.
 */
@Component
public class ConditionSchemaValidator {

    private static final String SCHEMA_PATH = "schema/parse-output.schema.json";

    private final String schemaText;
    private final Schema schema;

    public ConditionSchemaValidator() {
        try (InputStream in = new ClassPathResource(SCHEMA_PATH).getInputStream()) {
            this.schemaText = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(schemaText);
    }

    public List<String> validate(JsonNode node) {
        return schema.validate(node).stream()
                .map(Error::getMessage)
                .sorted()
                .toList();
    }

    public String schemaText() {
        return schemaText;
    }
}
