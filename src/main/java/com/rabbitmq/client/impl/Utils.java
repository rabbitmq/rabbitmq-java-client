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

package com.rabbitmq.client.impl;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.MalformedFrameException;

import java.util.function.Consumer;

import static java.lang.String.format;

final class Utils {

  @SuppressWarnings("rawtypes")
  private static final Consumer NO_OP_CONSUMER = o -> {};

  private static final int AVAILABLE_PROCESSORS =
      Integer.parseInt(
          System.getProperty(
              "rabbitmq.amqp.client.availableProcessors",
              String.valueOf(Runtime.getRuntime().availableProcessors())));

  private Utils() {}

  static int availableProcessors() {
    return AVAILABLE_PROCESSORS;
  }

  @SuppressWarnings("unchecked")
  static <T> Consumer<T> noOpConsumer() {
    return (Consumer<T>) NO_OP_CONSUMER;
  }

  /**
   * Caps the inbound message body size to the smaller of {@code maxInboundMessageBodySize}
   * and the negotiated {@code frameMax}, treating a {@code frameMax} of 0 as "no limit"
   * (per the AMQP connection.tune negotiation) rather than a literal, smaller-than-everything
   * value.
   */
  static int inboundFrameMax(int maxInboundMessageBodySize, int frameMax) {
    int effectiveFrameMax = frameMax == 0 ? Integer.MAX_VALUE : frameMax;
    return Math.min(maxInboundMessageBodySize, effectiveFrameMax);
  }

  static int framePayloadLimit(int frameMax) {
    if (frameMax <= 0) {
      return Integer.MAX_VALUE;
    } else if (frameMax < AMQP.FRAME_MIN_SIZE) {
      return AMQP.FRAME_MIN_SIZE - AMQCommand.EMPTY_FRAME_SIZE;
    } else {
      return frameMax - AMQCommand.EMPTY_FRAME_SIZE;
    }
  }

  static void enforceFrameMax(int framePayloadSize, int framePayloadLimit) throws MalformedFrameException {
    if (framePayloadSize < 0 || framePayloadSize > framePayloadLimit) {
      throw new MalformedFrameException(
          format(
              "Frame size is invalid (%d), maximum allowed size is %d. "
                  + "The limit is the protocol minimum frame size before connection tuning, "
                  + "then the negotiated frame max capped by "
                  + "ConnectionFactory#setMaxInboundMessageBodySize.",
              frameSizeFromPayloadSize(framePayloadSize), frameSizeFromPayloadSize(framePayloadLimit)));
    }
  }

  private static int frameSizeFromPayloadSize(int limit) {
    return limit + AMQCommand.EMPTY_FRAME_SIZE;
  }
}
