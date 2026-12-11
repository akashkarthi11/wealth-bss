package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

// Reads the start of a movie file without any tool: tells MP4 from WebM and, for MP4, the picture size and codec. Nothing is re-encoded.
public final class MovieFileInspector {

	// What the file showed: container (mp4, webm), codec and picture size (empty when unknown).
	public record Info(String container, String codec, Integer width, Integer height) {
	}

	private static final int MAX_MOOV = 32 * 1024 * 1024;

	private MovieFileInspector() {
	}

	// Returns null when the file is neither MP4 nor WebM.
	public static Info inspect(Path file) throws IOException {
		try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
			byte[] head = new byte[12];
			if (raf.length() < 12) {
				return null;
			}
			raf.readFully(head);
			if ((head[0] & 0xFF) == 0x1A && (head[1] & 0xFF) == 0x45 && (head[2] & 0xFF) == 0xDF && (head[3] & 0xFF) == 0xA3) {
				return new Info("webm", "webm", null, null);
			}
			if (!"ftyp".equals(new String(head, 4, 4, StandardCharsets.ISO_8859_1))) {
				return null;
			}
			return mp4(raf);
		}
	}

	private static Info mp4(RandomAccessFile raf) throws IOException {
		long length = raf.length();
		long pos = 0;
		while (pos + 8 <= length) {
			raf.seek(pos);
			long size = raf.readInt() & 0xFFFFFFFFL;
			byte[] type = new byte[4];
			raf.readFully(type);
			long header = 8;
			if (size == 1) {
				size = raf.readLong();
				header = 16;
			} else if (size == 0) {
				size = length - pos;
			}
			if (size < header) {
				return null;
			}
			if ("moov".equals(new String(type, StandardCharsets.ISO_8859_1))) {
				long body = size - header;
				if (body > MAX_MOOV || pos + size > length) {
					return new Info("mp4", null, null, null);
				}
				byte[] moov = new byte[(int) body];
				raf.seek(pos + header);
				raf.readFully(moov);
				return video(moov);
			}
			pos += size;
		}
		return new Info("mp4", null, null, null);
	}

	private static Info video(byte[] moov) {
		for (int[] trak : children(moov, 0, moov.length, "trak")) {
			int[] mdia = child(moov, trak[0], trak[1], "mdia");
			int[] hdlr = mdia == null ? null : child(moov, mdia[0], mdia[1], "hdlr");
			if (hdlr == null || hdlr[1] - hdlr[0] < 12 || !"vide".equals(text(moov, hdlr[0] + 8))) {
				continue;
			}
			Integer width = null;
			Integer height = null;
			int[] tkhd = child(moov, trak[0], trak[1], "tkhd");
			if (tkhd != null) {
				int version = moov[tkhd[0]];
				int at = tkhd[0] + (version == 1 ? 88 : 76);
				if (at + 8 <= tkhd[1]) {
					width = ByteBuffer.wrap(moov, at, 4).getInt() >>> 16;
					height = ByteBuffer.wrap(moov, at + 4, 4).getInt() >>> 16;
				}
			}
			String codec = null;
			int[] minf = mdia == null ? null : child(moov, mdia[0], mdia[1], "minf");
			int[] stbl = minf == null ? null : child(moov, minf[0], minf[1], "stbl");
			int[] stsd = stbl == null ? null : child(moov, stbl[0], stbl[1], "stsd");
			if (stsd != null && stsd[1] - stsd[0] >= 16) {
				codec = text(moov, stsd[0] + 12);
			}
			return new Info("mp4", codec, width, height);
		}
		return new Info("mp4", null, null, null);
	}

	private static String text(byte[] data, int at) {
		return new String(data, at, 4, StandardCharsets.ISO_8859_1);
	}

	// Payload ranges {start, end} of every child box of the given type inside data[from, to).
	private static java.util.List<int[]> children(byte[] data, int from, int to, String type) {
		java.util.List<int[]> found = new java.util.ArrayList<>();
		int pos = from;
		while (pos + 8 <= to) {
			long size = ByteBuffer.wrap(data, pos, 4).getInt() & 0xFFFFFFFFL;
			if (size < 8 || pos + size > to) {
				break;
			}
			if (type.equals(text(data, pos + 4))) {
				found.add(new int[] { pos + 8, (int) (pos + size) });
			}
			pos += (int) size;
		}
		return found;
	}

	private static int[] child(byte[] data, int from, int to, String type) {
		java.util.List<int[]> found = children(data, from, to, type);
		return found.isEmpty() ? null : found.get(0);
	}
}
