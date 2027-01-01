package com.wealth.bss.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;

class VoiceClientTest {

	private static final int RATE = 24000;

	// Spoken lines as tones of these lengths, half a second of quiet between them.
	private static short[] tones(double... seconds) {
		int total = RATE / 5;
		for (double one : seconds) {
			total += (int) (one * RATE) + RATE / 2;
		}
		short[] samples = new short[total];
		int at = RATE / 5;
		for (double one : seconds) {
			for (int i = 0; i < (int) (one * RATE); i++) {
				samples[at + i] = (short) (8000 * Math.sin(i * 2 * Math.PI * 440 / RATE));
			}
			at += (int) (one * RATE) + RATE / 2;
		}
		return samples;
	}

	@Test
	void theSoundIsCutIntoItsLinesAtThePauses() {
		List<int[]> cuts = VoiceClient.split(tones(1.0, 2.0, 1.0), RATE, List.of("one two", "three four five six", "seven eight"));
		assertEquals(3, cuts.size());
		assertEquals(1.0, (cuts.get(0)[1] - cuts.get(0)[0]) / (double) RATE, 0.2);
		assertEquals(2.0, (cuts.get(1)[1] - cuts.get(1)[0]) / (double) RATE, 0.2);
		assertTrue(cuts.get(1)[0] >= cuts.get(0)[1] - RATE / 5);
	}

	@Test
	void tooFewPausesAreRefused() {
		assertThrows(VoiceClient.VoiceException.class, () -> VoiceClient.split(tones(1.0), RATE, List.of("one", "two", "three")));
	}

	@Test
	void eachLineStartsWithItsShotAndTheTrackIsAsLongAsTheVideo() {
		short[] samples = tones(1.0, 1.0);
		VoiceClient.Spoken spoken = new VoiceClient.Spoken(samples, RATE);
		byte[] wav = VoiceClient.track(spoken, VoiceClient.split(samples, RATE, List.of("one", "two")), List.of(0, 4), 6);
		assertEquals(44 + 6 * RATE * 2, wav.length);
		assertEquals("RIFF", new String(wav, 0, 4));
		ByteBuffer read = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
		assertEquals(RATE, read.getInt(24));
		// quiet between the lines, sound where the second shot starts
		assertEquals(0, read.getShort(44 + 3 * RATE * 2));
		int loud = 0;
		for (int i = 0; i < RATE / 2; i++) {
			loud = Math.max(loud, Math.abs(read.getShort(44 + (4 * RATE + i) * 2)));
		}
		assertTrue(loud > 4000);
	}

	@Test
	void aLineLongerThanTheVideoIsCutAtItsEnd() {
		short[] samples = tones(3.0);
		byte[] wav = VoiceClient.track(new VoiceClient.Spoken(samples, RATE), List.of(new int[] { 0, samples.length }), List.of(0), 2);
		assertEquals(44 + 2 * RATE * 2, wav.length);
	}

	@Test
	void theAnswerOfTheServiceIsReadAsPlainSamples() {
		ByteBuffer raw = ByteBuffer.allocate(RATE * 2).order(ByteOrder.LITTLE_ENDIAN);
		raw.putShort(0, (short) 1234);
		String answer = "{\"candidates\":[{\"content\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/L16;codec=pcm;rate=24000\",\"data\":\"" + Base64.getEncoder().encodeToString(raw.array()) + "\"}}]}}]}";
		VoiceClient.Spoken spoken = VoiceClient.read(answer);
		assertEquals(RATE, spoken.rate());
		assertEquals(1234, spoken.samples()[0]);
		assertThrows(VoiceClient.VoiceException.class, () -> VoiceClient.read("{\"candidates\":[]}"));
		assertThrows(VoiceClient.VoiceException.class, () -> VoiceClient.read("not json"));
	}

	@Test
	void withoutASetUpAiNothingIsAsked() {
		assertThrows(VoiceClient.VoiceException.class, () -> new VoiceClient("", "", "model", "voice").speak(List.of("one"), "en"));
	}
}
