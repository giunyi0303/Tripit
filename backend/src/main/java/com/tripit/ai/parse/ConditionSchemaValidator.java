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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * LLM 출력의 1단계 검증: JSON 스키마 (타입, 필수 키, 허용값).
 * 같은 스키마 파일을 프롬프트의 {jsonSchema} 자리에도 넣어 출력 형식과 검증 기준을 하나로 맞춘다.
 */
@Component
public class ConditionSchemaValidator {

    private static final String SCHEMA_PATH = "schema/parse-output.schema.json";
    /** 이전 조건을 고칠 때의 출력. 바꿀 필드만 있으면 되므로 필수 필드가 없다. */
    private static final String EDIT_SCHEMA_PATH = "schema/parse-edit-output.schema.json";
    /** parse_v3부터: 희망사항(avoid, pace, fixedFields, unsupported)을 더한 출력 */
    private static final String V3_SCHEMA_PATH = "schema/parse-output-v3.schema.json";
    /** parse_v4부터: 꼭 할 활동(requiredActivities)과 숙소 조건(stayPolicy)을 더한 출력 */
    private static final String V4_SCHEMA_PATH = "schema/parse-output-v4.schema.json";
    /** parse_v5: parse_v3에서 예산을 말한 금액(budgetAmount)과 기준(budgetUnits)으로 나눈 출력 */
    private static final String V5_SCHEMA_PATH = "schema/parse-output-v5.schema.json";

    private final String schemaText;
    private final Schema schema;

    public ConditionSchemaValidator() {
        this(SCHEMA_PATH);
    }

    static ConditionSchemaValidator forEdit() {
        return new ConditionSchemaValidator(EDIT_SCHEMA_PATH);
    }

    static ConditionSchemaValidator forWishes() {
        return new ConditionSchemaValidator(V3_SCHEMA_PATH);
    }

    static ConditionSchemaValidator forMusts() {
        return new ConditionSchemaValidator(V4_SCHEMA_PATH);
    }

    static ConditionSchemaValidator forBudgetUnits() {
        return new ConditionSchemaValidator(V5_SCHEMA_PATH);
    }

    private ConditionSchemaValidator(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            this.schemaText = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(schemaText);
    }

    public List<String> validate(JsonNode node) {
        return schema.validate(node).stream()
                .map(ConditionSchemaValidator::describe)
                .sorted()
                .toList();
    }

    /** 스키마에 걸린 최상위 필드. 빠진 필수 필드도 포함한다. */
    public Set<String> invalidFields(JsonNode node) {
        Set<String> fields = new HashSet<>();
        for (Error error : schema.validate(node)) {
            if (error.getInstanceLocation().getNameCount() > 0) {
                fields.add(error.getInstanceLocation().getName(0));
            } else if (error.getProperty() != null) {
                fields.add(error.getProperty());
            }
        }
        return fields;
    }

    /** 메시지에는 어느 필드인지가 없어 위치를 앞에 붙인다. LLM에 다시 요청할 때도 이 문구를 쓴다. */
    private static String describe(Error error) {
        String location = error.getInstanceLocation().toString();
        return location.isEmpty() ? error.getMessage() : location + ": " + error.getMessage();
    }

    public String schemaText() {
        return schemaText;
    }
}
