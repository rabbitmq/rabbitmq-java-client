// Copyright (c) 2007-2026 Broadcom. All Rights Reserved. The term "Broadcom" refers to Broadcom
// Inc. and/or its subsidiaries.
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

package com.rabbitmq.client.impl.nio;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.MalformedFrameException;
import com.rabbitmq.client.impl.AMQCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class NioUtilsTest {

  @Test
  void enforceFrameMaxAcceptsPayloadsUpToTheLimit() throws MalformedFrameException {
    int limit = NioUtils.framePayloadLimit(AMQP.FRAME_MIN_SIZE);
    NioUtils.enforceFrameMax(0, limit);
    NioUtils.enforceFrameMax(limit, limit);
  }

  @ValueSource(ints = {-1, AMQP.FRAME_MIN_SIZE - AMQCommand.EMPTY_FRAME_SIZE + 1})
  @ParameterizedTest
  void enforceFrameMaxRejectsInvalidPayloadSizes(int payloadSize) {
    int limit = NioUtils.framePayloadLimit(AMQP.FRAME_MIN_SIZE);
    assertThatThrownBy(() -> NioUtils.enforceFrameMax(payloadSize, limit))
        .isInstanceOf(MalformedFrameException.class)
        .hasMessageContaining("(" + (payloadSize + AMQCommand.EMPTY_FRAME_SIZE) + ")")
        .hasMessageContaining("maximum allowed size is " + AMQP.FRAME_MIN_SIZE)
        .hasMessageContaining("ConnectionFactory#setMaxInboundMessageBodySize");
  }
}
