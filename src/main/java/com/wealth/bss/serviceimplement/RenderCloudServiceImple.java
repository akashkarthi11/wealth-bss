package com.wealth.bss.serviceimplement;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao.Cloud;
import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.config.KaggleClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRenderCloudService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Kaggle works as one more render laptop: the app starts a private Kaggle script with a render key made for that session, and cuts the key when the session ends.
@Service
public class RenderCloudServiceImple implements IfRenderCloudService {

	private static final KarthiLogger LOGGER = new KarthiLogger(RenderCloudServiceImple.class);
	private static final Pattern ACCOUNT = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9-]{2,49}$");
	private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9_-]{20,200}$");
	private static final Pattern SITE = Pattern.compile("^https://[A-Za-z0-9.-]+(:\\d+)?$");
	static final String SLUG = "wealth-render-worker";
	static final String TITLE = "Wealth render worker";
	static final String LAPTOP_NAME = "Kaggle graphics";
	static final String DEFAULT_SITE = "https://wealthapp-pro.vercel.app";
	static final int HOURS_DEFAULT = 25;
	static final int HOURS_MAX = 30;
	static final int IDLE_MINUTES = 10;
	// A laptop row that called in this long ago is at work.
	static final long HEARD_SECONDS = 150;
	static final long START_LIMIT_SECONDS = 20 * 60;
	static final long SILENT_LIMIT_SECONDS = 15 * 60;

	static final String READY = "ready";
	static final String STARTING = "starting";
	static final String WORKING = "working";
	static final String PROBLEM = "problem";

	static final String NOTE_NO_KEY = "Add a Kaggle key first.";
	static final String NOTE_FIELDS = "Give your Kaggle user name and the key from Kaggle > Settings > API.";
	static final String NOTE_LOCK = "The server cannot lock keys just now, so the key was not saved.";
	static final String NOTE_KEY_REFUSED = "Kaggle did not accept the key.";
	static final String NOTE_UNREACHABLE = "Kaggle could not be reached from the server. Try again in a while.";
	static final String NOTE_SAVED = "Saved. Kaggle accepted the key.";
	static final String NOTE_SETTINGS = "Saved.";
	static final String NOTE_BUSY = "Kaggle is working. Stop it first.";
	static final String NOTE_STARTED = "Kaggle is starting. It shows as a laptop when it is ready, in a few minutes.";
	static final String NOTE_RUNNING = "Kaggle is already working.";
	static final String NOTE_HOURS = "This week's hours are used up.";
	static final String NOTE_STOPPED = "Stopped. Its unfinished part goes to a laptop.";
	static final String NOTE_NOT_RUNNING = "Kaggle is not working now.";
	static final String NOTE_REMOVED = "The Kaggle key is removed.";
	static final String NOTE_UNREADABLE = "The saved key cannot be read on the server. Add it again.";
	static final String NOTE_NOT_STARTED = "Kaggle did not start the work.";
	static final String NOTE_SILENT = "Kaggle went silent.";
	static final String NOTE_UNKNOWN = "There is no such call.";

	private static final SecureRandom RANDOM = new SecureRandom();
	private static final ObjectMapper JSON = new ObjectMapper();

	// Runs on Kaggle. It holds the session's render key; nothing is printed or left in the output folder.
	private static final String WORKER = """
			# Wealth render worker. Started by the Wealth app: renders waiting video parts, then stops by itself.
			import os, subprocess
			SITE = "@@SITE@@"
			def sh(line):
			    print("+ " + line, flush=True)
			    subprocess.run(line, shell=True, check=True)
			home = "/tmp/wealth"
			os.makedirs(home, exist_ok=True)
			os.chdir(home)
			sh("nvidia-smi --query-gpu=name,memory.total --format=csv,noheader || true")
			sh("curl -fsSL https://nodejs.org/dist/v22.12.0/node-v22.12.0-linux-x64.tar.gz | tar -xz")
			os.environ["PATH"] = home + "/node-v22.12.0-linux-x64/bin:" + os.environ["PATH"]
			sh("curl -fsSL -o chrome.deb https://dl.google.com/linux/direct/google-chrome-stable_current_amd64.deb")
			sh("apt-get install -y -qq ./chrome.deb > apt.log 2>&1 || (apt-get update -qq >> apt.log 2>&1 && apt-get install -y -qq ./chrome.deb >> apt.log 2>&1)")
			sh("command -v ffmpeg > /dev/null || apt-get install -y -qq ffmpeg >> apt.log 2>&1")
			sh("curl -fsSL -o get.mjs " + SITE + "/cartoon-kit/get.mjs && node get.mjs")
			os.chdir("cartoon-kit")
			os.environ.update(RENDER_KEY="@@KEY@@", FFMPEG="ffmpeg", FARM_HOME=home + "/.farm")
			sh("node cartoon/farm.js setup " + SITE)
			subprocess.run("node cartoon/farm.js work --until-idle @@IDLE@@", shell=True)
			""";

	private final IfWealthRenderCloudDao dao;
	private final IfWealthRenderDao renderDao;
	private final IfWealthCharacterDao characterDao;
	private final KaggleClient kaggle;
	private final SettingsCipher cipher;
	private final IfRequestContextService requestContextService;
	private final String site;
	private final Executor worker;
	private final AtomicBoolean checking = new AtomicBoolean();

	@Autowired
	public RenderCloudServiceImple(IfWealthRenderCloudDao dao, IfWealthRenderDao renderDao, IfWealthCharacterDao characterDao, KaggleClient kaggle, SettingsCipher cipher,
			IfRequestContextService requestContextService, @Value("${WEALTH_PUBLIC_URL:}") String publicUrl) {
		this(dao, renderDao, characterDao, kaggle, cipher, requestContextService, publicUrl, Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "render-cloud");
			thread.setDaemon(true);
			return thread;
		}));
	}

	RenderCloudServiceImple(IfWealthRenderCloudDao dao, IfWealthRenderDao renderDao, IfWealthCharacterDao characterDao, KaggleClient kaggle, SettingsCipher cipher,
			IfRequestContextService requestContextService, String publicUrl, Executor worker) {
		this.worker = worker;
		this.dao = dao;
		this.renderDao = renderDao;
		this.characterDao = characterDao;
		this.kaggle = kaggle;
		this.cipher = cipher;
		this.requestContextService = requestContextService;
		String trimmed = publicUrl == null ? "" : publicUrl.trim().replaceAll("/+$", "");
		this.site = SITE.matcher(trimmed).matches() ? trimmed : DEFAULT_SITE;
	}

	@Override
	public AiCallResultDto owner(AiCallRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		if (request == null || request.getCall() == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		Map<String, Object> data = request.getData() == null ? Map.of() : request.getData();
		switch (request.getCall()) {
		case "view":
			return view(userId, true, "");
		case "save":
			return save(userId, data);
		case "settings":
			return settings(userId, data);
		case "test":
			return test(userId);
		case "stop":
			return stop(userId);
		case "remove":
			return remove(userId);
		default:
			return result(false, NOTE_UNKNOWN, new LinkedHashMap<>());
		}
	}

	private AiCallResultDto save(String userId, Map<String, Object> data) {
		String account = text(data, "account"), key = text(data, "key");
		if (!ACCOUNT.matcher(account).matches() || !KEY.matcher(key).matches()) {
			return view(userId, false, NOTE_FIELDS);
		}
		Cloud old = dao.find(userId);
		if (old != null && old.runSeconds() >= 0) {
			return view(userId, false, NOTE_BUSY);
		}
		if (!cipher.isConfigured()) {
			return view(userId, false, NOTE_LOCK);
		}
		KaggleClient.Result checked = kaggle.check(account, key);
		if (checked.answer() != KaggleClient.Answer.OK) {
			return view(userId, false, refusal(checked));
		}
		dao.save(userId, account, cipher.encrypt(key), key.substring(key.length() - 4), hours(data), video(data));
		return view(userId, true, NOTE_SAVED);
	}

	private AiCallResultDto settings(String userId, Map<String, Object> data) {
		return dao.saveSettings(userId, hours(data), video(data)) ? view(userId, true, NOTE_SETTINGS) : view(userId, false, NOTE_NO_KEY);
	}

	private AiCallResultDto test(String userId) {
		Cloud cloud = dao.find(userId);
		if (cloud == null) {
			return view(userId, false, NOTE_NO_KEY);
		}
		String note = start(cloud, "test");
		return view(userId, NOTE_STARTED.equals(note), note);
	}

	private AiCallResultDto stop(String userId) {
		Cloud cloud = dao.find(userId);
		if (cloud == null || cloud.runSeconds() < 0) {
			return view(userId, false, cloud == null ? NOTE_NO_KEY : NOTE_NOT_RUNNING);
		}
		end(cloud, READY, "");
		return view(userId, true, NOTE_STOPPED);
	}

	private AiCallResultDto remove(String userId) {
		Cloud cloud = dao.find(userId);
		if (cloud == null) {
			return view(userId, false, NOTE_NO_KEY);
		}
		if (cloud.runSeconds() >= 0) {
			end(cloud, READY, "");
		}
		if (cloud.laptopId() != null) {
			renderDao.deleteLaptop(userId, cloud.laptopId());
		}
		dao.delete(userId);
		return view(userId, true, NOTE_REMOVED);
	}

	// Called every minute by the video tick. Kaggle is asked on a thread of its own, and a check still running is not started twice.
	@Override
	public void tick() {
		if (!checking.compareAndSet(false, true)) {
			return;
		}
		try {
			worker.execute(() -> {
				try {
					check();
				} finally {
					checking.set(false);
				}
			});
		} catch (RuntimeException e) {
			checking.set(false);
			LOGGER.error("Online graphics check was not started: " + e.getClass().getSimpleName());
		}
	}

	private void check() {
		java.util.List<Cloud> all;
		try {
			all = dao.findAll();
		} catch (RuntimeException e) {
			LOGGER.error("Online graphics could not be read: " + e.getClass().getSimpleName());
			return;
		}
		for (Cloud cloud : all) {
			try {
				check(cloud);
			} catch (RuntimeException e) {
				LOGGER.error("Online graphics check failed: " + e.getClass().getSimpleName());
			}
		}
	}

	private void check(Cloud cloud) {
		boolean open = cloud.runSeconds() >= 0;
		if (!open) {
			if (STARTING.equals(cloud.state()) || WORKING.equals(cloud.state())) {
				dao.saveState(cloud.id(), READY, cloud.note());
			} else if (READY.equals(cloud.state()) && cloud.video() && hoursLeft(cloud) && dao.waiting(cloud.userId()) > 0) {
				start(cloud, "work");
			}
			return;
		}
		if (!hoursLeft(cloud)) {
			end(cloud, READY, NOTE_HOURS);
			return;
		}
		long silent = cloud.silentSeconds();
		if (silent >= 0 && silent <= HEARD_SECONDS) {
			if (!WORKING.equals(cloud.state())) {
				dao.saveState(cloud.id(), WORKING, "");
			}
			return;
		}
		if (silent < 0 && cloud.runSeconds() < START_LIMIT_SECONDS) {
			return;
		}
		// It never called, or it stopped calling: Kaggle says whether the script is still there.
		String key = cipher.decrypt(cloud.keyEnc());
		KaggleClient.Status status = key == null ? null : kaggle.status(cloud.account(), key, SLUG);
		boolean alive = status != null && status.answer() == KaggleClient.Answer.OK && ("running".equals(status.status()) || "queued".equals(status.status()));
		if (silent < 0) {
			end(cloud, READY, NOTE_NOT_STARTED + (status == null || status.failure().isEmpty() ? "" : " " + status.failure()));
		} else if (!alive || silent > SILENT_LIMIT_SECONDS) {
			boolean finished = status != null && "complete".equals(status.status());
			end(cloud, READY, finished ? "" : alive ? NOTE_SILENT : NOTE_SILENT + (status == null || status.failure().isEmpty() ? "" : " " + status.failure()));
		}
	}

	// Starts a session; the note says what happened. Only NOTE_STARTED means it started.
	private String start(Cloud cloud, String why) {
		if (cloud.runSeconds() >= 0) {
			return NOTE_RUNNING;
		}
		if (!hoursLeft(cloud)) {
			return NOTE_HOURS;
		}
		String key = cipher.decrypt(cloud.keyEnc());
		if (key == null) {
			dao.saveState(cloud.id(), PROBLEM, NOTE_UNREADABLE);
			return NOTE_UNREADABLE;
		}
		if (!dao.openRun(cloud.id(), why)) {
			return NOTE_RUNNING;
		}
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String renderKey = RenderServiceImple.KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		String hash = SmsServiceImple.hashOf(renderKey), hint = renderKey.substring(renderKey.length() - 4);
		String laptopId = cloud.laptopId();
		if (laptopId == null || !dao.newKey(cloud.userId(), laptopId, hash, hint)) {
			laptopId = renderDao.insertLaptop(cloud.userId(), LAPTOP_NAME, hash, hint);
			dao.saveLaptop(cloud.id(), laptopId);
		}
		String script = WORKER.replace("@@SITE@@", site).replace("@@KEY@@", renderKey).replace("@@IDLE@@", String.valueOf(IDLE_MINUTES));
		KaggleClient.Result pushed = kaggle.push(cloud.account(), key, SLUG, TITLE, script);
		if (pushed.answer() == KaggleClient.Answer.OK) {
			dao.saveState(cloud.id(), STARTING, "");
			return NOTE_STARTED;
		}
		String note = refusal(pushed);
		renderDao.revokeLaptop(cloud.userId(), laptopId);
		dao.closeRun(cloud.id(), note, "");
		// A refused key needs the owner; anything else may work at the next try.
		dao.saveState(cloud.id(), pushed.answer() == KaggleClient.Answer.KEY_REFUSED ? PROBLEM : READY, note);
		return note;
	}

	// Ends the open session: its key is cut, so the script on Kaggle stops at its next call, and an unfinished part goes back.
	private void end(Cloud cloud, String state, String note) {
		String card = "";
		if (cloud.laptopId() != null) {
			String health = dao.laptopHealth(cloud.laptopId());
			try {
				card = health == null ? "" : JSON.readTree(health).path("gpu").asText("");
			} catch (java.io.IOException e) {
				card = "";
			}
			renderDao.revokeLaptop(cloud.userId(), cloud.laptopId());
			renderDao.releaseParts(cloud.userId(), cloud.laptopId());
			characterDao.release(cloud.userId(), cloud.laptopId());
		}
		dao.closeRun(cloud.id(), note.isEmpty() ? "done" : note, card.length() > 120 ? card.substring(0, 120) : card);
		dao.saveState(cloud.id(), state, note);
	}

	private AiCallResultDto view(String userId, boolean ok, String note) {
		Cloud cloud = dao.find(userId);
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("canLock", cipher.isConfigured());
		data.put("hoursLimit", HOURS_MAX);
		if (cloud == null) {
			data.put("cloud", null);
			return result(ok, note, data);
		}
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("account", cloud.account());
		map.put("hint", cloud.hint());
		map.put("addedAt", cloud.createdAt());
		map.put("hoursMax", cloud.hoursMax());
		map.put("video", cloud.video());
		map.put("state", cloud.runSeconds() >= 0 && READY.equals(cloud.state()) ? STARTING : cloud.state());
		map.put("note", cloud.note());
		map.put("usedMinutes", cloud.usedMinutes());
		IfWealthRenderCloudDao.Work work = cloud.laptopId() == null || cloud.runSeconds() < 0 ? null : dao.workingOn(cloud.laptopId());
		map.put("work", work == null ? null : Map.of("title", work.title(), "part", work.part(), "parts", work.parts()));
		IfWealthRenderCloudDao.Run run = dao.lastRun(cloud.id());
		Map<String, Object> last = new LinkedHashMap<>();
		if (run != null) {
			last.put("startedAt", run.startedAt());
			last.put("endedAt", run.endedAt());
			last.put("why", run.why());
			last.put("card", run.card());
			last.put("endedAs", run.endedAs());
		}
		map.put("run", run == null ? null : last);
		data.put("cloud", map);
		return result(ok, note, data);
	}

	private static boolean hoursLeft(Cloud cloud) {
		return cloud.usedMinutes() < cloud.hoursMax() * 60L;
	}

	private static String refusal(KaggleClient.Result result) {
		switch (result.answer()) {
		case KEY_REFUSED:
			return NOTE_KEY_REFUSED;
		case UNREACHABLE:
			return NOTE_UNREACHABLE;
		default:
			return result.note().isEmpty() ? "Kaggle refused." : "Kaggle refused: " + result.note();
		}
	}

	private static String text(Map<String, Object> data, String name) {
		return data.get(name) instanceof String s ? s.trim() : "";
	}

	private static int hours(Map<String, Object> data) {
		int hours = data.get("hoursMax") instanceof Number n ? n.intValue() : HOURS_DEFAULT;
		return Math.max(1, Math.min(HOURS_MAX, hours));
	}

	private static boolean video(Map<String, Object> data) {
		return !(data.get("video") instanceof Boolean b) || b;
	}

	private static AiCallResultDto result(boolean ok, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall("cloud");
		result.setOk(ok);
		result.setCode(ok ? "ok" : "refused");
		result.setNote(note);
		result.setData(data);
		return result;
	}
}
