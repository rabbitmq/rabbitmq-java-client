// Copyright (c) 2019-2026 Broadcom. All Rights Reserved. The term "Broadcom" refers to Broadcom Inc. and/or its subsidiaries.
//
// This software, the RabbitMQ Java client library, is triple-licensed under the
// Mozilla Public License 2.0 ("MPL"), the GNU General Public License version 2
// ("GPL") and the Apache License version 2 ("ASL"). For the MPL, please see
// LICENSE-MPL-RabbitMQ. For the GPL, please see LICENSE-GPL2.  For the ASL,
// please see LICENSE-APACHE2.
//
// This software is distributed on an "AS IS" basis, WITHOUT WARRANTY OF ANY KIND,
// either express or implied. See the LICENSE file for specific language governing
// rights and limitations of this software.
//
// If you have any questions regarding licensing, please contact us at
// info@rabbitmq.com.

package com.rabbitmq.client.impl;

import org.junit.jupiter.api.Test;

import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class ValueWriterTest {

    @Test
    public void writingOverlyLargeBigDecimalShouldFail() {
        assertThatThrownBy(() -> {
            OutputStream outputStream = new OutputStream() {
                @Override
                public void write(int b) {
                }
            };
            DataOutputStream dataOutputStream = new DataOutputStream(outputStream);
            ValueWriter valueWriter = new ValueWriter(dataOutputStream);
            valueWriter.writeFieldValue(new BigDecimal(Integer.MAX_VALUE).add(new BigDecimal(1)));
        }).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void writingOverlyLargeScaleInBigDecimalShouldFail() {
        assertThatThrownBy(() -> {
            OutputStream outputStream = new OutputStream() {
                @Override
                public void write(int b) {
                }
            };
            DataOutputStream dataOutputStream = new DataOutputStream(outputStream);
            ValueWriter valueWriter = new ValueWriter(dataOutputStream);
            valueWriter.writeFieldValue(new BigDecimal(BigInteger.ONE, 500));
        }).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void bigDecimalWrittenAndReadMatches() throws IOException {
        BigDecimal value = new BigDecimal(BigInteger.valueOf(56), 3);
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        DataOutputStream dataOutputStream = new DataOutputStream(outputStream);
        ValueWriter valueWriter = new ValueWriter(dataOutputStream);
        valueWriter.writeFieldValue(value);

        BigDecimal read = (BigDecimal) ValueReader.readFieldValue(new DataInputStream(new ByteArrayInputStream(outputStream.toByteArray())));
        assertThat(read).isEqualTo(value);
    }

    @Test
    public void writingArrayNestingAtMaxDepthShouldSucceed() throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        new ValueWriter(new DataOutputStream(outputStream))
            .writeFieldValue(nestedArray(ValueReader.MAX_FIELD_VALUE_NESTING_DEPTH));
        Object read = ValueReader.readFieldValue(new DataInputStream(new ByteArrayInputStream(outputStream.toByteArray())));
        assertThat(read).isInstanceOf(List.class);
    }

    @Test
    public void writingExcessiveArrayNestingShouldFail() {
        ValueWriter valueWriter = new ValueWriter(new DataOutputStream(new ByteArrayOutputStream()));
        assertThatThrownBy(() -> valueWriter.writeFieldValue(nestedArray(ValueReader.MAX_FIELD_VALUE_NESTING_DEPTH + 1)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void writingTableNestingAtMaxDepthShouldSucceed() throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        new ValueWriter(new DataOutputStream(outputStream))
            .writeFieldValue(nestedTable(ValueReader.MAX_FIELD_VALUE_NESTING_DEPTH));
        Object read = ValueReader.readFieldValue(new DataInputStream(new ByteArrayInputStream(outputStream.toByteArray())));
        assertThat(read).isInstanceOf(Map.class);
    }

    @Test
    public void writingExcessiveTableNestingShouldFail() {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        ValueWriter valueWriter = new ValueWriter(new DataOutputStream(outputStream));
        assertThatThrownBy(() -> valueWriter.writeTable(nestedTable(ValueReader.MAX_FIELD_VALUE_NESTING_DEPTH + 1)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(outputStream.size()).isZero();
    }

    @Test
    public void writingExcessiveArrayNestingWithWriteArrayShouldFailBeforeWriting() {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        ValueWriter valueWriter = new ValueWriter(new DataOutputStream(outputStream));
        assertThatThrownBy(() -> valueWriter.writeArray(nestedArray(ValueReader.MAX_FIELD_VALUE_NESTING_DEPTH + 1)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(outputStream.size()).isZero();
    }

    @Test
    public void writingObjectArrayNestingAtMaxDepthShouldSucceed() throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        new ValueWriter(new DataOutputStream(outputStream))
            .writeArray(nestedObjectArray(ValueReader.MAX_FIELD_VALUE_NESTING_DEPTH));
        assertThat(outputStream.size()).isPositive();
    }

    @Test
    public void writingExcessiveObjectArrayNestingShouldFail() {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        ValueWriter valueWriter = new ValueWriter(new DataOutputStream(outputStream));
        assertThatThrownBy(() -> valueWriter.writeArray(nestedObjectArray(ValueReader.MAX_FIELD_VALUE_NESTING_DEPTH + 1)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(outputStream.size()).isZero();
    }

    @Test
    public void writingMixedNestingAtMaxDepthShouldSucceed() throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        new ValueWriter(new DataOutputStream(outputStream))
            .writeFieldValue(nestedMixed(ValueReader.MAX_FIELD_VALUE_NESTING_DEPTH));
        Object read = ValueReader.readFieldValue(new DataInputStream(new ByteArrayInputStream(outputStream.toByteArray())));
        assertThat(read).isInstanceOf(List.class);
    }

    @Test
    public void writingExcessiveMixedNestingShouldFail() {
        ValueWriter valueWriter = new ValueWriter(new DataOutputStream(new ByteArrayOutputStream()));
        assertThatThrownBy(() -> valueWriter.writeFieldValue(nestedMixed(ValueReader.MAX_FIELD_VALUE_NESTING_DEPTH + 1)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void writingNullArrayShouldWriteEmptyArray() throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        ValueWriter valueWriter = new ValueWriter(new DataOutputStream(outputStream));
        valueWriter.writeArray((List<?>) null);
        valueWriter.writeArray((Object[]) null);
        assertThat(outputStream.toByteArray()).isEqualTo(new byte[8]);
    }

    private static Object[] nestedObjectArray(int levels) {
        Object[] current = new Object[0];
        for (int i = 0; i < levels; i++) {
            current = new Object[] {current};
        }
        return current;
    }

    private static Object nestedMixed(int levels) {
        Object current = new ArrayList<>();
        for (int i = 0; i < levels; i++) {
            current = i % 2 == 0
                ? Collections.singletonMap("", current)
                : Collections.singletonList(current);
        }
        return current;
    }

    private static List<Object> nestedArray(int levels) {
        List<Object> current = new ArrayList<>();
        for (int i = 0; i < levels; i++) {
            List<Object> outer = new ArrayList<>();
            outer.add(current);
            current = outer;
        }
        return current;
    }

    private static Map<String, Object> nestedTable(int levels) {
        Map<String, Object> current = Collections.emptyMap();
        for (int i = 0; i < levels; i++) {
            current = Collections.singletonMap("", current);
        }
        return current;
    }
}
