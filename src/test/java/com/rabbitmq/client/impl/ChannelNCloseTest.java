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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.TrafficListener;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

public class ChannelNCloseTest {

  ExecutorService executorService;
  ConsumerWorkService consumerWorkService;

  @BeforeEach
  void init() {
    executorService = Executors.newSingleThreadExecutor();
    consumerWorkService = new ConsumerWorkService(executorService, null, 1000, 1000);
  }

  @AfterEach
  void tearDown() {
    consumerWorkService.shutdown();
    executorService.shutdownNow();
  }

  @Test
  void closeInIoLoopThreadDoesNotWaitForCloseOk() throws Exception {
    TrafficListener trafficListener = Mockito.mock(TrafficListener.class);
    AMQConnection connection = ioLoopThreadConnection(trafficListener);
    ChannelN channel = new ChannelN(connection, 1, consumerWorkService);
    AtomicInteger shutdownListenerCalls = new AtomicInteger();
    channel.addShutdownListener(cause -> shutdownListenerCalls.incrementAndGet());

    assertTimeoutPreemptively(Duration.ofSeconds(5), () -> channel.close());

    Mockito.verify(trafficListener)
        .write(Mockito.argThat(c -> c.getMethod() instanceof AMQP.Channel.Close));
    assertThat(channel.isOpen()).isFalse();
    assertThat(shutdownListenerCalls).hasValue(0);
    // the channel number must not be reused before the close-ok
    Mockito.verify(connection, Mockito.never()).disconnectChannel(channel);

    channel.handleCompleteInboundCommand(new AMQCommand(new AMQImpl.Channel.CloseOk()));

    assertThat(shutdownListenerCalls).hasValue(1);
    Mockito.verify(connection).disconnectChannel(channel);
  }

  @Test
  void closeInIoLoopThreadThrowsIfCloseCannotBeSent() throws Exception {
    AMQConnection connection = ioLoopThreadConnectionFailingOnWrite();
    ChannelN channel = new ChannelN(connection, 1, consumerWorkService);
    AtomicInteger shutdownListenerCalls = new AtomicInteger();
    channel.addShutdownListener(cause -> shutdownListenerCalls.incrementAndGet());

    assertThatThrownBy(channel::close).isInstanceOf(IOException.class);

    assertThat(channel.isOpen()).isFalse();
    assertThat(shutdownListenerCalls).hasValue(0);
    Mockito.verify(connection, Mockito.never()).disconnectChannel(channel);
  }

  @Test
  void abortInIoLoopThreadReleasesChannelIfCloseCannotBeSent() throws Exception {
    AMQConnection connection = ioLoopThreadConnectionFailingOnWrite();
    ChannelN channel = new ChannelN(connection, 1, consumerWorkService);
    AtomicInteger shutdownListenerCalls = new AtomicInteger();
    channel.addShutdownListener(cause -> shutdownListenerCalls.incrementAndGet());

    channel.abort();

    assertThat(channel.isOpen()).isFalse();
    assertThat(shutdownListenerCalls).hasValue(1);
    Mockito.verify(connection).disconnectChannel(channel);
  }

  private static AMQConnection ioLoopThreadConnection(TrafficListener trafficListener) {
    AMQConnection connection = Mockito.mock(AMQConnection.class);
    Mockito.when(connection.getTrafficListener()).thenReturn(trafficListener);
    Mockito.when(connection.isInIoLoopThread()).thenReturn(true);
    return connection;
  }

  private static AMQConnection ioLoopThreadConnectionFailingOnWrite() throws IOException {
    AMQConnection connection = ioLoopThreadConnection(Mockito.mock(TrafficListener.class));
    Mockito.doThrow(new IOException("connection reset")).when(connection).writeFrame(Mockito.any());
    return connection;
  }
}
