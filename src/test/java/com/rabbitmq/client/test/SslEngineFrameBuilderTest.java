// Copyright (c) 2007-2026 Broadcom. All Rights Reserved.
// The term "Broadcom" refers to Broadcom Inc. and/or its subsidiaries.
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.impl.Frame;
import com.rabbitmq.client.impl.nio.SslEngineFrameBuilder;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.channels.ReadableByteChannel;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Date;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult.HandshakeStatus;
import javax.net.ssl.TrustManagerFactory;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class SslEngineFrameBuilderTest {

  private static final String TLS_1_3 = "TLSv1.3";
  private static final byte[] FRAME = {1, 0, 0, 0, 0, 0, 3, 1, 2, 3, (byte) AMQP.FRAME_END};

  SSLEngine client, server;
  ByteBuffer serverToClient;
  SslEngineFrameBuilder builder;

  @BeforeEach
  void init() throws Exception {
    assumeTrue(
        Arrays.asList(SSLContext.getDefault().getSupportedSSLParameters().getProtocols())
            .contains(TLS_1_3));

    char[] password = "password".toCharArray();
    KeyStore keyStore = selfSignedKeyStore(password);
    KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    kmf.init(keyStore, password);
    TrustManagerFactory tmf =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    tmf.init(keyStore);

    SSLContext serverContext = SSLContext.getInstance(TLS_1_3);
    serverContext.init(kmf.getKeyManagers(), null, null);
    SSLContext clientContext = SSLContext.getInstance(TLS_1_3);
    clientContext.init(null, tmf.getTrustManagers(), null);

    server = serverContext.createSSLEngine();
    server.setUseClientMode(false);
    client = clientContext.createSSLEngine("localhost", 5671);
    client.setUseClientMode(true);

    int packetBufferSize = client.getSession().getPacketBufferSize();
    ByteBuffer clientToServer = ByteBuffer.allocate(packetBufferSize * 4);
    serverToClient = ByteBuffer.allocate(packetBufferSize * 4);

    handshake(client, server, clientToServer, serverToClient);
    assertThat(client.getSession().getProtocol()).isEqualTo(TLS_1_3);
    // the TLS 1.3 server sends NewSessionTicket record(s) after the client completed the handshake
    assertThat(serverToClient.position()).isPositive();

    ByteBuffer plainIn = ByteBuffer.allocate(client.getSession().getApplicationBufferSize());
    plainIn.flip();
    builder =
        new SslEngineFrameBuilder(
            client, plainIn, serverToClient, mock(ReadableByteChannel.class), Integer.MAX_VALUE);
  }

  @Test
  void postHandshakeRecordsAndFrameInSameRead() throws Exception {
    server.wrap(ByteBuffer.wrap(FRAME), serverToClient);
    serverToClient.flip();

    Frame frame = null;
    int attempts = 0;
    while (frame == null && attempts++ < 10) {
      frame = builder.readFrame();
    }

    assertFrame(frame);
    assertThat(serverToClient.hasRemaining()).isFalse();
    assertThat(builder.readFrame()).isNull();
  }

  @Test
  void postHandshakeRecordsAndFrameInSeparateReads() throws Exception {
    serverToClient.flip();

    int attempts = 0;
    while (!builder.isUnderflowHandlingEnabled() && attempts++ < 10) {
      assertThat(builder.readFrame()).isNull();
    }
    assertThat(builder.isUnderflowHandlingEnabled()).isTrue();

    // the cipher buffer has been compacted, new network data is appended to it
    server.wrap(ByteBuffer.wrap(FRAME), serverToClient);
    serverToClient.flip();

    assertFrame(builder.readFrame());
    assertThat(serverToClient.hasRemaining()).isFalse();
  }

  private static void assertFrame(Frame frame) {
    assertThat(frame).isNotNull();
    assertThat(frame.getType()).isEqualTo(1);
    assertThat(frame.getChannel()).isZero();
    assertThat(frame.getPayload()).containsExactly(1, 2, 3);
  }

  private static void handshake(
      SSLEngine client, SSLEngine server, ByteBuffer clientToServer, ByteBuffer serverToClient)
      throws Exception {
    ByteBuffer clientApp = ByteBuffer.allocate(client.getSession().getApplicationBufferSize());
    ByteBuffer serverApp = ByteBuffer.allocate(server.getSession().getApplicationBufferSize());
    client.beginHandshake();
    server.beginHandshake();
    int iterations = 0;
    while (isHandshaking(client) || isHandshaking(server)) {
      if (iterations++ > 1000) {
        throw new IllegalStateException("TLS handshake did not complete");
      }
      progress(client, clientToServer, serverToClient, clientApp);
      progress(server, serverToClient, clientToServer, serverApp);
    }
  }

  private static boolean isHandshaking(SSLEngine engine) {
    HandshakeStatus status = engine.getHandshakeStatus();
    return status != HandshakeStatus.NOT_HANDSHAKING && status != HandshakeStatus.FINISHED;
  }

  private static void progress(SSLEngine engine, ByteBuffer out, ByteBuffer in, ByteBuffer app)
      throws Exception {
    switch (engine.getHandshakeStatus()) {
      case NEED_WRAP:
        engine.wrap(ByteBuffer.allocate(0), out);
        break;
      case NEED_UNWRAP:
        in.flip();
        engine.unwrap(in, app);
        in.compact();
        break;
      case NEED_TASK:
        Runnable task;
        while ((task = engine.getDelegatedTask()) != null) {
          task.run();
        }
        break;
      default:
        break;
    }
  }

  private static KeyStore selfSignedKeyStore(char[] password) throws Exception {
    KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    KeyPair kp = kpg.generateKeyPair();
    X500Name name = new X500NameBuilder().addRDN(BCStyle.CN, "localhost").build();
    JcaX509v3CertificateBuilder certificateBuilder =
        new JcaX509v3CertificateBuilder(
            name,
            BigInteger.valueOf(new SecureRandom().nextInt(Integer.MAX_VALUE)),
            Date.from(Instant.now().minus(1, ChronoUnit.DAYS)),
            Date.from(Instant.now().plus(1, ChronoUnit.DAYS)),
            name,
            kp.getPublic());
    X509Certificate certificate =
        new JcaX509CertificateConverter()
            .getCertificate(
                certificateBuilder.build(
                    new JcaContentSignerBuilder("SHA256WithRSAEncryption").build(kp.getPrivate())));
    KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
    keyStore.load(null, password);
    keyStore.setKeyEntry("default", kp.getPrivate(), password, new Certificate[] {certificate});
    return keyStore;
  }
}
