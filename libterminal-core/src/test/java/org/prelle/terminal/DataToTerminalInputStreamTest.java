package org.prelle.terminal;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.Test;
import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.ansi.ANSILayer;

public class DataToTerminalInputStreamTest {

	@Test(timeout = 5000)
	public void testWriteLargerThanRingBuffer() throws Exception {
		DataToTerminalInputStream stream = new DataToTerminalInputStream();
		byte[] expected = new byte[100_000];
		new Random(42).nextBytes(expected);

		CompletableFuture<byte[]> reader = CompletableFuture.supplyAsync(() -> {
			try {
				ByteArrayOutputStream baos = new ByteArrayOutputStream();
				byte[] buf = new byte[4096];
				int n;
				while ((n = stream.read(buf)) != -1) {
					baos.write(buf, 0, n);
				}
				return baos.toByteArray();
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		});

		stream.writeToTerminal(expected);
		stream.close();

		byte[] actual = reader.get(4, TimeUnit.SECONDS);
		assertArrayEquals(expected, actual);
	}

	@Test(timeout = 5000)
	public void testKittyImageChunksThroughAnsiLayerDoNotDeadlock() throws Exception {
		DataToTerminalInputStream stream = new DataToTerminalInputStream();
		MUDEventPipeline pipeline = new MUDEventPipeline("test-kitty");
		pipeline.then(new ANSILayer()).then(stream);

		// Build a realistic multi-chunk Kitty PNG APC sequence (~64 KB base64 in 4096-byte chunks) followed by a login prompt
		byte[] fakeImage = new byte[48_000];
		new Random(123).nextBytes(fakeImage);
		String b64 = Base64.getEncoder().encodeToString(fakeImage);

		ByteArrayOutputStream expectedOut = new ByteArrayOutputStream();
		int chunkSize = 4096;
		for (int offset = 0; offset < b64.length(); offset += chunkSize) {
			int end = Math.min(offset + chunkSize, b64.length());
			boolean first = (offset == 0);
			boolean more = (end < b64.length());
			String header = first
					? "\u001b_Ga=T,r=40,s=1024,c=128,t=d,f=100,v=768,i=0,m=" + (more ? 1 : 0) + ";"
					: "\u001b_Gm=" + (more ? 1 : 0) + ";";
			expectedOut.writeBytes(header.getBytes(StandardCharsets.US_ASCII));
			expectedOut.writeBytes(b64.substring(offset, end).getBytes(StandardCharsets.US_ASCII));
			expectedOut.writeBytes("\u001b\\".getBytes(StandardCharsets.US_ASCII));
		}
		expectedOut.writeBytes("What is your name? ".getBytes(StandardCharsets.UTF_8));
		byte[] wireData = expectedOut.toByteArray();

		CompletableFuture<byte[]> reader = CompletableFuture.supplyAsync(() -> {
			try {
				ByteArrayOutputStream baos = new ByteArrayOutputStream();
				byte[] buf = new byte[8192];
				int n;
				while ((n = stream.read(buf)) != -1) {
					baos.write(buf, 0, n);
				}
				return baos.toByteArray();
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		});

		// Feed in 1024-byte TCP chunks just like TCPMUDConnection does
		for (int off = 0; off < wireData.length; off += 1024) {
			int len = Math.min(1024, wireData.length - off);
			byte[] tcpChunk = new byte[len];
			System.arraycopy(wireData, off, tcpChunk, 0, len);
			pipeline.fireReceive(new BinaryDataEvent(tcpChunk));
		}
		stream.close();

		byte[] actual = reader.get(4, TimeUnit.SECONDS);
		assertArrayEquals(wireData, actual);
	}

	@Test(timeout = 5000)
	public void testReadWithOffsetAndWraparound() throws Exception {
		DataToTerminalInputStream stream = new DataToTerminalInputStream();
		byte[] first = new byte[10_000];
		byte[] second = new byte[10_000];
		for (int i = 0; i < first.length; i++) first[i] = (byte) (i & 0xFF);
		for (int i = 0; i < second.length; i++) second[i] = (byte) ((i + 7) & 0xFF);

		stream.writeToTerminal(first);
		byte[] target = new byte[10_010];
		int total = 0;
		while (total < first.length) {
			int n = stream.read(target, 5 + total, first.length - total);
			total += n;
		}
		assertEquals(first.length, total);
		byte[] extractedFirst = new byte[first.length];
		System.arraycopy(target, 5, extractedFirst, 0, first.length);
		assertArrayEquals(first, extractedFirst);

		// Now write second block which wraps around the 16384-byte ring buffer
		stream.writeToTerminal(second);
		stream.close();

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		byte[] buf = new byte[1024];
		int n;
		while ((n = stream.read(buf, 0, buf.length)) != -1) {
			baos.write(buf, 0, n);
		}
		assertArrayEquals(second, baos.toByteArray());
	}

	@Test(timeout = 5000)
	public void testDataFromTerminalOutputStreamLargeWriteAndClose() throws Exception {
		DataFromTerminalOutputStream stream = new DataFromTerminalOutputStream();
		byte[] expected = new byte[10_000];
		new Random(99).nextBytes(expected);

		CompletableFuture<byte[]> reader = CompletableFuture.supplyAsync(() -> {
			try {
				ByteArrayOutputStream baos = new ByteArrayOutputStream();
				int b;
				while ((b = stream.getAsInputStream().read()) != -1) {
					baos.write(b);
				}
				return baos.toByteArray();
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		});

		stream.write(expected);
		stream.close();

		byte[] actual = reader.get(4, TimeUnit.SECONDS);
		assertArrayEquals(expected, actual);
	}
}
