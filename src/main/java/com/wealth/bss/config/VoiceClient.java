package com.wealth.bss.config;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

// A computer voice for an AI video: every line is spoken in one request, then the sound is cut into its lines at the pauses.
@Component
public class VoiceClient {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final Pattern RATE = Pattern.compile("rate=(\\d+)");
	private static final Pattern LANGUAGE = Pattern.compile("^[a-z]{2}$");
	static final int SECONDS = 240;
	static final int LINES_MAX = 120;

	// Sound as 16-bit samples, one channel.
	public record Spoken(short[] samples, int rate) {
	}

	public static final class VoiceException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public VoiceException(String message) {
			super(message, null, false, false);
		}
	}

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
	private final String baseUrl;
	private final String apiKey;
	private final String model;
	private final String voiceName;

	@Autowired
	public VoiceClient(@Value("${spring.ai.openai.base-url:}") String baseUrl, @Value("${spring.ai.openai.api-key:}") String apiKey, @Value("${WEALTH_VOICE_MODEL:gemini-3.8-flash-tts}") String model,
			@Value("${WEALTH_VOICE_NAME:Sulafat}") String voiceName) {
		this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
		this.apiKey = apiKey == null ? "" : apiKey;
		this.model = model;
		this.voiceName = voiceName;
	}

	// The lines spoken one after the other, with a pause between them. language: two letters, such as ta or en.
	public Spoken speak(List<String> lines, String language) {
		if (baseUrl.isEmpty() || apiKey.isEmpty()) {
			throw new VoiceException("The app's AI is not set up.");
		}
		if (lines.isEmpty() || lines.size() > LINES_MAX) {
			throw new VoiceException("There is nothing to say.");
		}
		ObjectNode body = JSON.createObjectNode();
		body.putArray("contents").addObject().putArray("parts").addObject().put("text", String.join("\n\n", lines));
		ObjectNode config = body.putObject("generationConfig");
		config.putArray("responseModalities").add("AUDIO");
		ObjectNode speech = config.putObject("speechConfig");
		speech.putObject("voiceConfig").putObject("prebuiltVoiceConfig").put("voiceName", voiceName);
		if (language != null && LANGUAGE.matcher(language).matches()) {
			speech.put("languageCode", "en".equals(language) ? "en-US" : language + "-IN");
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/v1beta/models/" + model + ":generateContent")).timeout(Duration.ofSeconds(SECONDS)).header("x-goog-api-key", apiKey)
				.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build();
		HttpResponse<String> reply;
		try {
			reply = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new VoiceException("The voice service could not be reached.");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new VoiceException("The voice was stopped.");
		}
		if (reply.statusCode() == 429) {
			throw new VoiceException("The voice service's free limit for today is used up.");
		}
		if (reply.statusCode() / 100 != 2) {
			throw new VoiceException("The voice service answered HTTP " + reply.statusCode() + ".");
		}
		return read(reply.body());
	}

	// The sound in the service's answer; it comes as plain samples, or as a WAV file.
	static Spoken read(String answer) {
		try {
			JsonNode parts = JSON.readTree(answer).path("candidates").path(0).path("content").path("parts");
			for (JsonNode part : parts) {
				JsonNode sound = part.path("inlineData");
				if (sound.path("data").asText("").isEmpty()) {
					continue;
				}
				byte[] data = Base64.getDecoder().decode(sound.path("data").asText());
				Matcher said = RATE.matcher(sound.path("mimeType").asText(""));
				int rate = said.find() ? Integer.parseInt(said.group(1)) : 24000;
				int from = 0;
				if (data.length > 44 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F') {
					rate = ByteBuffer.wrap(data, 24, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
					from = 44;
				}
				short[] samples = new short[(data.length - from) / 2];
				ByteBuffer.wrap(data, from, samples.length * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
				if (rate < 8000 || rate > 48000 || samples.length < rate / 2) {
					throw new VoiceException("The voice came back empty.");
				}
				return new Spoken(samples, rate);
			}
		} catch (IOException | IllegalArgumentException e) {
			throw new VoiceException("The voice service sent an answer that could not be read.");
		}
		throw new VoiceException("No sound came back.");
	}

	private record Path(double cost, int at, List<int[]> cuts) {
	}

	// Where each line starts and ends, in samples: the pauses are chosen that give every line a length close to its share of the letters.
	public static List<int[]> split(short[] samples, int rate, List<String> lines) {
		int step = rate / 100;
		int steps = samples.length / step;
		boolean[] quiet = new boolean[steps];
		for (int p = 0; p < steps; p++) {
			int loud = 0;
			for (int k = 0; k < step; k += 4) {
				loud = Math.max(loud, Math.abs(samples[p * step + k]));
			}
			quiet[p] = loud < 350;
		}
		List<int[]> gaps = new ArrayList<>();
		for (int i = 0; i < steps;) {
			int j = i;
			while (j < steps && quiet[j] == quiet[i]) {
				j++;
			}
			if (quiet[i] && j - i >= 12) {
				gaps.add(new int[] { i, j });
			}
			i = j;
		}
		int first = !gaps.isEmpty() && gaps.get(0)[0] == 0 ? gaps.remove(0)[1] : 0;
		int end = !gaps.isEmpty() && gaps.get(gaps.size() - 1)[1] >= steps ? gaps.remove(gaps.size() - 1)[0] : steps;
		if (gaps.size() < lines.size() - 1) {
			throw new VoiceException("The voice made only " + gaps.size() + " pauses for " + lines.size() + " lines.");
		}
		double[] size = new double[lines.size()];
		double all = 0;
		for (int i = 0; i < size.length; i++) {
			size[i] = lines.get(i).codePoints().filter(Character::isLetter).count() + 2;
			all += size[i];
		}
		List<Path> best = List.of(new Path(0, first, List.of()));
		for (int i = 0; i < size.length; i++) {
			double want = (end - first) * size[i] / all;
			List<int[]> stops = i == size.length - 1 ? List.of(new int[] { end, end }) : gaps;
			List<Path> next = new ArrayList<>();
			for (int[] gap : stops) {
				Path top = null;
				for (Path path : best) {
					int length = gap[0] - path.at();
					if (length < 40) {
						continue;
					}
					double off = Math.log(length / want);
					double cost = path.cost() + 4 * off * off - Math.min(gap[1] - gap[0], 120) / 60.0;
					if (top == null || cost < top.cost()) {
						List<int[]> cuts = new ArrayList<>(path.cuts());
						cuts.add(new int[] { path.at(), gap[0] });
						top = new Path(cost, gap[1], cuts);
					}
				}
				if (top != null) {
					next.add(top);
				}
			}
			best = next;
		}
		if (best.isEmpty()) {
			throw new VoiceException("The voice could not be cut into its lines.");
		}
		List<int[]> ranges = new ArrayList<>();
		for (int[] cut : best.get(0).cuts()) {
			ranges.add(new int[] { Math.max(0, cut[0] - 4) * step, Math.min(steps, cut[1] + 8) * step });
		}
		return ranges;
	}

	// One sound track as long as the video: each line starts with its shot, or when the line before it has ended.
	public static byte[] track(Spoken spoken, List<int[]> ranges, List<Integer> startSeconds, int totalSeconds) {
		int rate = spoken.rate();
		short[] track = new short[totalSeconds * rate];
		int free = 0;
		for (int i = 0; i < ranges.size(); i++) {
			int at = Math.max(startSeconds.get(i) * rate, free);
			int length = Math.max(0, Math.min(ranges.get(i)[1] - ranges.get(i)[0], track.length - at));
			System.arraycopy(spoken.samples(), ranges.get(i)[0], track, Math.min(at, track.length), length);
			free = at + length + rate / 5;
		}
		ByteBuffer wav = ByteBuffer.allocate(44 + track.length * 2).order(ByteOrder.LITTLE_ENDIAN);
		wav.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + track.length * 2).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1)
				.putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt(track.length * 2);
		wav.asShortBuffer().put(track);
		ByteArrayOutputStream out = new ByteArrayOutputStream(wav.capacity());
		out.writeBytes(wav.array());
		return out.toByteArray();
	}
}
