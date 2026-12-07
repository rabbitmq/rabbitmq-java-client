// Copyright (c) 2007-2026 Broadcom. All Rights Reserved. The term "Broadcom" refers to Broadcom Inc. and/or its subsidiaries.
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

package com.rabbitmq.client.test.functional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import com.rabbitmq.client.RecoverableConnection;
import com.rabbitmq.client.impl.ExternalMechanism;
import org.junit.jupiter.api.Test;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.AlreadyClosedException;
import com.rabbitmq.client.test.BrokerTestCase;
import com.rabbitmq.client.test.TestUtils;
import com.rabbitmq.tools.Host;

public class UserIDHeader extends BrokerTestCase {
    private static final AMQP.BasicProperties GOOD = new AMQP.BasicProperties.Builder().userId("guest").build();
    private static final AMQP.BasicProperties BAD = new AMQP.BasicProperties.Builder().userId("not the guest, honest").build();

    @Test public void validUserId() throws IOException {
        publish(GOOD);
    }

    @Test public void invalidUserId() {
        try {
            publish(BAD);
            fail("Accepted publish with incorrect user ID");
        } catch (IOException e) {
            checkShutdownSignal(AMQP.PRECONDITION_FAILED, e);
        } catch (AlreadyClosedException e) {
            checkShutdownSignal(AMQP.PRECONDITION_FAILED, e);
        }
    }

    @Test public void impersonatedUserId() throws IOException, TimeoutException {
        Host.rabbitmqctl("set_user_tags guest administrator impersonator");
        try (Connection c = connectionFactory.newConnection()){
            publish(BAD, c.createChannel());
        } finally {
            Host.rabbitmqctl("set_user_tags guest administrator");
        }
    }

    @Test public void userIdFromUsername() throws Exception {
        ConnectionFactory cf = TestUtils.connectionFactory().setUserIdFromUsername(true);
        try (Connection c = cf.newConnection()) {
            Channel ch = c.createChannel();
            String q = ch.queueDeclare().getQueue();
            ch.basicPublish("", q, null, "".getBytes());
            ch.basicPublish("", q, new AMQP.BasicProperties.Builder().contentType("text/plain").build(), "".getBytes());
            GetResponse response = ch.basicGet(q, true);
            assertThat(response.getProps().getUserId()).isEqualTo("guest");
            response = ch.basicGet(q, true);
            assertThat(response.getProps().getUserId()).isEqualTo("guest");
            assertThat(response.getProps().getContentType()).isEqualTo("text/plain");
        }
    }

    @Test public void userIdFromUsernameKeepsUserIdAlreadySet() throws Exception {
        Host.rabbitmqctl("set_user_tags guest administrator impersonator");
        ConnectionFactory cf = TestUtils.connectionFactory().setUserIdFromUsername(true);
        try (Connection c = cf.newConnection()) {
            Channel ch = c.createChannel();
            String q = ch.queueDeclare().getQueue();
            ch.basicPublish("", q, BAD, "".getBytes());
            assertThat(ch.basicGet(q, true).getProps().getUserId()).isEqualTo(BAD.getUserId());
        } finally {
            Host.rabbitmqctl("set_user_tags guest administrator");
        }
    }

    @Test public void userIdFromUsernameAfterRecovery() throws Exception {
        ConnectionFactory cf = TestUtils.connectionFactory()
            .setUserIdFromUsername(true)
            .setNetworkRecoveryInterval(100);
        cf.setAutomaticRecoveryEnabled(true);
        try (Connection c = cf.newConnection(generateConnectionName())) {
            Channel ch = c.createChannel();
            String q = ch.queueDeclare("", true, false, false, null).getQueue();
            try {
                TestUtils.closeAndWaitForRecovery((RecoverableConnection) c);
                ch.basicPublish("", q, null, "".getBytes());
                assertThat(ch.basicGet(q, true).getProps().getUserId()).isEqualTo("guest");
            } finally {
                ch.queueDelete(q);
            }
        }
    }

    @Test public void userIdFromUsernameFailsWithEmptyUsername() {
        ConnectionFactory cf = TestUtils.connectionFactory().setUserIdFromUsername(true);
        cf.setUsername("");
        assertThatThrownBy(cf::newConnection)
            .isInstanceOf(IOException.class)
            .hasMessageContaining("empty username");
    }

    @Test public void userIdFromUsernameFailsWithExternalMechanism() {
        ConnectionFactory cf = TestUtils.connectionFactory().setUserIdFromUsername(true);
        cf.setSaslConfig(mechanisms -> new ExternalMechanism());
        assertThatThrownBy(cf::newConnection)
            .isInstanceOf(IOException.class)
            .hasMessageContaining("EXTERNAL");
    }

    @Test public void userIdNotSetByDefault() throws IOException {
        String q = channel.queueDeclare().getQueue();
        channel.basicPublish("", q, null, "".getBytes());
        assertThat(channel.basicGet(q, true).getProps().getUserId()).isNull();
    }

    private void publish(AMQP.BasicProperties properties) throws IOException {
        publish(properties, this.channel);
    }

    private void publish(AMQP.BasicProperties properties, Channel channel) throws IOException {
        channel.basicPublish("amq.fanout", "", properties, "".getBytes());
        channel.queueDeclare(); // To flush the channel
    }
}
