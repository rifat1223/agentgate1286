package io.agentgate.gateway.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.agentgate.gateway.common.BadRequestException;
import io.agentgate.gateway.common.RiskLevel;

class OpenApiImporterTest {

    private static final String SPEC = """
            openapi: 3.0.3
            info: { title: t, version: "1" }
            servers: [ { url: "http://demo:8081/" } ]
            components:
              schemas:
                Refund:
                  type: object
                  required: [orderId, amount]
                  properties:
                    orderId: { type: string, pattern: "^O[0-9]{4}$" }
                    amount: { type: number, minimum: 1 }
            paths:
              /orders/{orderId}:
                get:
                  operationId: get_order
                  summary: Look up an order
                  parameters:
                    - { name: orderId, in: path, required: true, schema: { type: string } }
                    - { name: customerId, in: query, required: true, schema: { type: string } }
                    - { name: X-Trace, in: header, schema: { type: string } }
              /refunds:
                post:
                  operationId: issue refund!
                  x-agentgate-risk: high
                  requestBody:
                    content:
                      application/json:
                        schema: { $ref: "#/components/schemas/Refund" }
            """;

    private final OpenApiImporter importer = new OpenApiImporter();

    @Test
    @SuppressWarnings("unchecked")
    void importsOperationsAsTools() {
        List<OpenApiImporter.ToolDraft> drafts = importer.parse(SPEC, null, null);
        assertThat(drafts).hasSize(2);

        OpenApiImporter.ToolDraft get = drafts.get(0);
        assertThat(get.name()).isEqualTo("get_order");
        assertThat(get.baseUrl()).isEqualTo("http://demo:8081");
        assertThat(get.risk()).isEqualTo(RiskLevel.LOW);
        assertThat(get.writeTool()).isFalse();
        assertThat(get.queryParams()).containsExactly("customerId");
        Map<String, Object> props = (Map<String, Object>) get.inputSchema().get("properties");
        assertThat(props).containsOnlyKeys("orderId", "customerId"); // header parameters are not agent input
        assertThat(get.inputSchema().get("additionalProperties")).isEqualTo(false);
        assertThat((List<String>) get.inputSchema().get("required")).containsExactly("orderId", "customerId");

        OpenApiImporter.ToolDraft post = drafts.get(1);
        assertThat(post.name()).isEqualTo("issue_refund");
        assertThat(post.risk()).isEqualTo(RiskLevel.HIGH);
        assertThat(post.writeTool()).isTrue();
        assertThat(post.bodyParams()).containsExactly("orderId", "amount");
    }

    @Test
    void defaultRiskAppliesWhenNoExtension() {
        assertThat(importer.parse(SPEC, "http://override", RiskLevel.MEDIUM).get(0).risk()).isEqualTo(RiskLevel.MEDIUM);
    }

    @Test
    void rejectsSwagger2AndGarbage() {
        assertThatThrownBy(() -> importer.parse("swagger: '2.0'\npaths: {}", null, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> importer.parse("- just\n- a list", null, null)).isInstanceOf(BadRequestException.class);
    }
}
