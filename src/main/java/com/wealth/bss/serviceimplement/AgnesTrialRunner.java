package com.wealth.bss.serviceimplement;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.config.AgnesClient;
import com.wealth.common.logger.KarthiLogger;

// Makes one AI trial clip of a character with Agnes AI, in the background: sends the first picture, waits, keeps the clip.
// A server restart ends the wait; the owner then takes the trial back and asks again.
@Component
public class AgnesTrialRunner {

	private static final KarthiLogger LOGGER = new KarthiLogger(AgnesTrialRunner.class);
	private static final ObjectMapper JSON = new ObjectMapper();
	static final String MAKER = "Agnes AI";
	static final String SHOT = "The face: head turn, blink, small smile";
	static final String WORDS = "The person in the picture turns the head slowly to one side and back, blinks once and smiles a little. "
			+ "The camera does not move. The face, the hair and the clothes stay exactly the same. Realistic, cinematic light.";
	static final int SECONDS = 5;
	// Agnes's free queue is often full: the request is tried again this many times.
	static final int FULL_TRIES = 30;
	static final List<String> ENDED_WELL = List.of("completed", "succeeded", "success", "done");
	static final List<String> ENDED_BADLY = List.of("failed", "error", "cancelled", "canceled");

	private final IfWealthCharacterDao dao;
	private final AgnesClient agnes;
	private final long pauseMillis;
	private final int tries;
	private final ExecutorService workers = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "agnes-trial");
		thread.setDaemon(true);
		return thread;
	});

	@org.springframework.beans.factory.annotation.Autowired
	public AgnesTrialRunner(IfWealthCharacterDao dao, AgnesClient agnes) {
		// Every 10 seconds for 15 minutes.
		this(dao, agnes, 10_000L, 90);
	}

	AgnesTrialRunner(IfWealthCharacterDao dao, AgnesClient agnes, long pauseMillis, int tries) {
		this.dao = dao;
		this.agnes = agnes;
		this.pauseMillis = pauseMillis;
		this.tries = tries;
	}

	public boolean ready() {
		return agnes.ready();
	}

	public String model() {
		return agnes.model();
	}

	// Empty when Agnes accepts the key, else what it said.
	public String check() {
		return agnes.check();
	}

	public void start(String characterId, String mime, byte[] picture) {
		workers.execute(() -> {
			try {
				make(characterId, mime, picture);
			} catch (RuntimeException e) {
				LOGGER.error("Agnes trial stopped: " + e.getClass().getSimpleName());
				dao.finishServiceTrial(characterId, "failed", MAKER + ": the server stopped the trial (" + e.getClass().getSimpleName() + ").", "{}");
			}
		});
	}

	// The whole trial of one character; public for the test.
	void make(String characterId, String mime, byte[] picture) {
		long began = System.currentTimeMillis();
		dao.serviceTrialProgress(characterId, MAKER + ": sending the picture");
		String data = "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(picture);
		AgnesClient.Made made = agnes.make(WORDS, data, SECONDS);
		for (int i = 1; !made.ok() && made.full() && i < FULL_TRIES; i++) {
			dao.serviceTrialProgress(characterId, MAKER + "'s queue is full; asking again (" + i + ")");
			try {
				Thread.sleep(pauseMillis * 3);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
			made = agnes.make(WORDS, data, SECONDS);
		}
		if (!made.ok()) {
			dao.finishServiceTrial(characterId, "failed", cut(MAKER + " did not take the request. It said: " + made.said()), "{}");
			return;
		}
		AgnesClient.Now now = new AgnesClient.Now("", "", "");
		for (int i = 0; i < tries; i++) {
			try {
				Thread.sleep(pauseMillis);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
			now = agnes.now(made.id());
			if (!now.address().isEmpty() || ENDED_WELL.contains(now.state()) || ENDED_BADLY.contains(now.state())) {
				break;
			}
			dao.serviceTrialProgress(characterId, cut(MAKER + " is making the clip" + (now.state().isEmpty() ? "" : " (" + now.state() + ")"), 200));
		}
		if (now.address().isEmpty()) {
			dao.finishServiceTrial(characterId, "failed", cut(MAKER + " gave no clip. Its last answer: " + now.said()), "{}");
			return;
		}
		byte[] clip = agnes.fetch(now.address(), CharacterServiceImple.TRIAL_CLIP_MAX);
		if (clip == null) {
			dao.finishServiceTrial(characterId, "failed", MAKER + " made a clip, but it could not be fetched or is larger than 16 MB.", "{}");
			return;
		}
		dao.saveTrialClip(characterId, 1, clip);
		double minutes = Math.round((System.currentTimeMillis() - began) / 6000.0) / 10.0;
		Map<String, Object> about = new LinkedHashMap<>();
		about.put("n", 1);
		about.put("shot", SHOT);
		about.put("seconds", SECONDS);
		about.put("minutes", minutes);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("model", agnes.model());
		result.put("software", MAKER);
		result.put("size", "720P, the shape of the picture");
		result.put("clips", List.of(about));
		String text;
		try {
			text = JSON.writeValueAsString(result);
		} catch (JsonProcessingException e) {
			text = "{}";
		}
		dao.finishServiceTrial(characterId, "done", "One clip, made by " + MAKER + " from the first picture ticked for AI video. Nobody watched it.", text);
	}

	private static String cut(String text) {
		return cut(text, 1000);
	}

	private static String cut(String text, int max) {
		return text.length() > max ? text.substring(0, max) : text;
	}
}
