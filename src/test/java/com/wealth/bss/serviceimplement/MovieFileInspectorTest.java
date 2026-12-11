package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MovieFileInspectorTest {

	private static byte[] box(String type, byte[]... parts) throws IOException {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		for (byte[] part : parts) {
			body.write(part);
		}
		ByteBuffer out = ByteBuffer.allocate(8 + body.size());
		out.putInt(8 + body.size());
		out.put(type.getBytes(StandardCharsets.ISO_8859_1));
		out.put(body.toByteArray());
		return out.array();
	}

	private static byte[] bytes(int length) {
		return new byte[length];
	}

	private static byte[] mp4(String codec, int width, int height) throws IOException {
		byte[] tkhdBody = ByteBuffer.allocate(84).putInt(76, width << 16).putInt(80, height << 16).array();
		byte[] hdlr = ByteBuffer.allocate(20).putInt(8, 0x76696465).array();
		byte[] entry = box(codec, bytes(8));
		byte[] stsd = box("stsd", bytes(8), entry);
		byte[] moov = box("moov", box("trak", box("tkhd", tkhdBody), box("mdia", box("hdlr", hdlr), box("minf", box("stbl", stsd)))));
		return concat(box("ftyp", "isom".getBytes(StandardCharsets.ISO_8859_1), bytes(4)), moov, box("mdat", bytes(16)));
	}

	private static byte[] concat(byte[]... parts) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (byte[] part : parts) {
			out.write(part);
		}
		return out.toByteArray();
	}

	@Test
	void readsMp4SizeAndCodec(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("a.mp4");
		Files.write(file, mp4("avc1", 1920, 1080));
		MovieFileInspector.Info info = MovieFileInspector.inspect(file);
		assertEquals("mp4", info.container());
		assertEquals("avc1", info.codec());
		assertEquals(1920, info.width());
		assertEquals(1080, info.height());
	}

	@Test
	void flagsHevcByItsCodecName(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("b.mp4");
		Files.write(file, mp4("hvc1", 1280, 720));
		assertEquals("hvc1", MovieFileInspector.inspect(file).codec());
	}

	@Test
	void recognisesWebmAndRejectsOtherFiles(@TempDir Path dir) throws IOException {
		Path webm = dir.resolve("c.webm");
		Files.write(webm, new byte[] { 0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0, 0, 0, 0, 0, 0, 0, 0, 0 });
		assertEquals("webm", MovieFileInspector.inspect(webm).container());
		Path text = dir.resolve("d.mp4");
		Files.writeString(text, "this is not a video file at all");
		assertNull(MovieFileInspector.inspect(text));
		Path tiny = dir.resolve("e.mp4");
		Files.writeString(tiny, "x");
		assertNull(MovieFileInspector.inspect(tiny));
	}
}
