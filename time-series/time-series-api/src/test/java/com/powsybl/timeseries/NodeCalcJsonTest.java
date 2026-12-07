/**
 * Copyright (c) 2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.timeseries;

import com.powsybl.commons.test.TestUtil;
import com.powsybl.timeseries.ast.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class NodeCalcJsonTest {

    @Test
    void testToJson() {
        // Given
        NodeCalc nodeCalc = createNodeCalc();
        // When
        String json = NodeCalc.toJson(nodeCalc);
        // Then
        String normalizedJson = TestUtil.normalizeLineSeparator(json);
        assertEquals(JSON_NODE_CALC, normalizedJson);
    }

    @Test
    void testParseJson() {
        // Given
        String jsonToParse = JSON_NODE_CALC;
        // When
        NodeCalc nodeCalc = NodeCalc.parseJson(jsonToParse);
        // Then
        NodeCalc expectedNodeCalc = createNodeCalc();
        assertEquals(expectedNodeCalc, nodeCalc);
    }

    @Test
    void testParseJsonNestingThreshold() {
        // Given
        int nestingCount = NodeCalc.JSON_READ_NESTING_THRESHOLD + 1;
        String nestedBinaryOps = """
                "binaryOp": {"op" :"PLUS",  "integer" : 0,
                """.repeat(nestingCount);
        String jsonToParse = """
                { %s "bigDecimal": 0 %s }
                """.formatted(nestedBinaryOps, "}".repeat(nestingCount));

        // When & Then
        TimeSeriesException timeSeriesException = assertThrows(TimeSeriesException.class,
                () -> NodeCalc.parseJson(jsonToParse));
        assertEquals("JSON parsing: Too much nested objects. Expecting less than 500. Consider increasing parameter timeseries.json-read-nesting-threshold", timeSeriesException.getMessage());
    }

    private static final String JSON_NODE_CALC = """
            {
              "binaryOp" : {
                "op" : "MINUS",
                "unaryOp" : {
                  "op" : "ABS",
                  "binaryOp" : {
                    "op" : "DIVIDE",
                    "binaryOp" : {
                      "op" : "PLUS",
                      "time" : {
                        "integer" : 11
                      },
                      "float" : 3.14
                    },
                    "binaryOp" : {
                      "op" : "MULTIPLY",
                      "double" : 2.4566,
                      "binaryOp" : {
                        "op" : "GREATER_THAN",
                        "bigDecimal" : 10,
                        "min" : {
                          "max" : {
                            "timeSeriesName" : "ts",
                            "value" : 10.0
                          },
                          "value" : 20.0
                        }
                      }
                    }
                  }
                },
                "bigDecimal" : 2.5
              }
            }""";

    private NodeCalc createNodeCalc() {
        return BinaryOperation.minus(
                UnaryOperation.abs(
                        BinaryOperation.div(
                                BinaryOperation.plus(
                                        new TimeNodeCalc(LiteralNodeCalc.createInteger(11)),
                                        LiteralNodeCalc.createFloat(3.14f)),
                                BinaryOperation.multiply(
                                        LiteralNodeCalc.createDouble(2.4566),
                                        BinaryOperation.greaterThan(
                                                LiteralNodeCalc.createBigDecimal(BigDecimal.TEN),
                                                new MinNodeCalc(
                                                        new MaxNodeCalc(
                                                                new TimeSeriesNameNodeCalc("ts"),
                                                                10),
                                                        20))))),
                LiteralNodeCalc.createBigDecimal(BigDecimal.valueOf(2.5)));
    }
}
