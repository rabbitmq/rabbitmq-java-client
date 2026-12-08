// Copyright (c) 2018-2026 Broadcom. All Rights Reserved. The term "Broadcom" refers to Broadcom Inc. and/or its subsidiaries.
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

package com.rabbitmq.client.test;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.Consumer;
import com.rabbitmq.client.DefaultConsumer;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.impl.StrictExceptionHandler;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

public class StrictExceptionHandlerTest {

    @Test
    public void tooLongClosingMessage() throws Exception {
        ConnectionFactory cf = TestUtils.connectionFactory();
        final CountDownLatch latch = new CountDownLatch(1);
        cf.setExceptionHandler(new StrictExceptionHandler() {

            @Override
            public void handleConsumerException(Channel channel, Throwable exception, Consumer consumer, String consumerTag, String methodName) {
                try {
                    super.handleConsumerException(channel, exception, consumer, consumerTag, methodName);
                } catch (IllegalArgumentException e) {
                    fail("No exception should caught");
                }
                latch.countDown();
            }
        });
        try (Connection c = cf.newConnection()) {
            Channel channel = c.createChannel();
            String queue = channel.queueDeclare().getQueue();
            channel.basicConsume(queue,
                new VeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryLongClassName(
                    channel
                ));
            channel.basicPublish("", queue, null, new byte[0]);
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    public void throwingConfirmListenerClosesChannelWithoutBlockingConnection() throws Exception {
        Connection c = TestUtils.connectionFactory().newConnection();
        try {
            Channel channel = c.createChannel();
            String queue = channel.queueDeclare().getQueue();
            channel.confirmSelect();
            CountDownLatch listenerCalled = new CountDownLatch(1);
            channel.addConfirmListener(
                (deliveryTag, multiple) -> {
                    listenerCalled.countDown();
                    throw new RuntimeException("thrown from ack callback");
                },
                (deliveryTag, multiple) -> { });
            CountDownLatch channelClosed = new CountDownLatch(1);
            channel.addShutdownListener(cause -> channelClosed.countDown());

            channel.basicPublish("", queue, null, "hello".getBytes(StandardCharsets.UTF_8));

            assertThat(listenerCalled.await(5, TimeUnit.SECONDS)).isTrue();
            assertChannelClosedAndConnectionUsable(c, channel, channelClosed, "ConfirmListener");
        } finally {
            c.abort(5000);
        }
    }

    @Test
    public void throwingReturnListenerClosesChannelWithoutBlockingConnection() throws Exception {
        Connection c = TestUtils.connectionFactory().newConnection();
        try {
            Channel channel = c.createChannel();
            CountDownLatch listenerCalled = new CountDownLatch(1);
            channel.addReturnListener(returnMessage -> {
                listenerCalled.countDown();
                throw new RuntimeException("thrown from return callback");
            });
            CountDownLatch channelClosed = new CountDownLatch(1);
            channel.addShutdownListener(cause -> channelClosed.countDown());

            channel.basicPublish("", UUID.randomUUID().toString(), true, null,
                "hello".getBytes(StandardCharsets.UTF_8));

            assertThat(listenerCalled.await(5, TimeUnit.SECONDS)).isTrue();
            assertChannelClosedAndConnectionUsable(c, channel, channelClosed, "ReturnListener");
        } finally {
            c.abort(5000);
        }
    }

    private static void assertChannelClosedAndConnectionUsable(Connection c, Channel channel,
        CountDownLatch channelClosed, String listener) throws Exception {
        assertThat(channelClosed.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(channel.isOpen()).isFalse();
        AMQP.Channel.Close closeReason = (AMQP.Channel.Close) channel.getCloseReason().getReason();
        assertThat(closeReason.getReplyText()).contains(listener);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<String> probe = executor.submit(() -> {
                Channel ch = c.createChannel(channel.getChannelNumber());
                assertThat(ch).isNotNull();
                String queue = ch.queueDeclare().getQueue();
                ch.close();
                return queue;
            });
            assertThat(probe).succeedsWithin(Duration.ofSeconds(5));
        } finally {
            executor.shutdownNow();
        }
        assertThat(c.isOpen()).isTrue();
    }

    static class VeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryLongClassName
        extends DefaultConsumer {

        public VeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryVeryLongClassName(
            Channel channel) {
            super(channel);
        }

        @Override
        public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties, byte[] body) {
            throw new RuntimeException();
        }
    }
}
