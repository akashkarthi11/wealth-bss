package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao.Cloud;
import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.config.KaggleClient;
import com.wealth.bss.config.ModalClient;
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
// A user may keep a few Kaggle accounts, each a different person's; waiting parts are shared between them.
// Modal is the same with one account: its worker is started over the web, costs credit, and so comes after Kaggle and stops at a money limit.
@Service
public class RenderCloudServiceImple implements IfRenderCloudService {

	private static final KarthiLogger LOGGER = new KarthiLogger(RenderCloudServiceImple.class);
	private static final Pattern ACCOUNT = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9-]{2,49}$");
	private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9_-]{20,200}$");
	private static final Pattern PERSON = Pattern.compile("^[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} .'-]{0,29}$");
	private static final Pattern ID = Pattern.compile("^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$");
	private static final Pattern SITE = Pattern.compile("^https://[A-Za-z0-9.-]+(:\\d+)?$");
	static final String SLUG = "wealth-render-worker";
	static final String TITLE = "Wealth render worker";
	static final String LAPTOP_NAME = "Kaggle · ";
	static final String PERSON_DEFAULT = "Me";
	static final String MODAL = "modal";
	static final String MODAL_NAME = "Modal";
	static final String KAGGLE_NAME = "Kaggle";
	static final long MODAL_START_SECONDS = 3 * 60;
	static final int MONEY_DEFAULT = 25;
	// Under Modal's free 30 dollars a month.
	static final int MONEY_MAX = 25;
	static final String ENDED_BY_OWNER = "stopped by you";
	// A session that makes an AI video trial; the run is kept as a test.
	static final String WHY_TRIAL = "trial";
	static final String WHY_TEST = "test";
	// A Modal session that makes AI shots; the run is kept as work.
	static final String WHY_SHOTS = "shots";
	static final int BIG_COST_TIMES = 2;
	static final String WHY_WORK = "work";
	static final int MOST = 3;
	static final String DEFAULT_SITE = "https://wealthapp-pro.vercel.app";
	static final int HOURS_DEFAULT = 25;
	static final int HOURS_MAX = 30;
	static final int IDLE_MINUTES = 10;
	static final int CLEAR_TRIES = 3;
	static final int SHOTS_IDLE_MINUTES = 3;
	// A laptop row that called in this long ago is at work.
	static final long HEARD_SECONDS = 150;
	static final long START_LIMIT_SECONDS = 20 * 60;
	// How long a session Kaggle still holds may wait for its machine.
	static final long QUEUE_LIMIT_SECONDS = 90 * 60;
	// The note columns hold 300 characters.
	private static final int NOTE_MAX = 300;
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
	static final String NOTE_SAVED_AS = "Saved. Kaggle accepted the key. It belongs to the Kaggle user %s, so that name is kept.";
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
	static final String NOTE_QUEUED = "Kaggle has it in its queue and has not given a machine yet. It is kept waiting for up to 90 minutes.";
	static final String NOTE_BOOTING = "Kaggle has started the machine; the script has not called yet.";
	static final String NOTE_SILENT = "Kaggle went silent.";
	static final String NOTE_UNKNOWN = "There is no such call.";
	static final String NOTE_WHICH = "Say which Kaggle account.";
	static final String NOTE_MOST = "You can keep up to " + MOST + " Kaggle accounts.";
	static final String NOTE_PERSON = "Say whose Kaggle account this is, in up to 30 letters.";
	static final String NOTE_ACCOUNT_TWICE = "That Kaggle account is already added.";
	static final String NOTE_PERSON_TWICE = "You already have a Kaggle account for that person. Each account must belong to a different person.";
	static final String NOTE_TWICE = "That Kaggle account or that person is already added.";
	static final String NOTE_NO_TRIAL = "No AI video trial is waiting. Ask for the trial clips on the character first.";
	static final String NOTE_NONE_FREE = "No Kaggle account is free now. Try again when one has stopped, or when its week has hours left.";
	static final String NOTE_TRIAL_STARTED = "Kaggle is starting. It gets the AI model you chose, then makes one clip. The clip shows on the character's sheet.";
	static final String NOTE_TRIAL_CUT = "Kaggle stopped before the trial was finished.";
	static final String NOTE_MODAL_FIELDS = "Give your Modal workspace name and the worker key.";
	static final String NOTE_MODAL_MOST = "You can keep one Modal account.";
	static final String NOTE_MODAL_SAVED = "Saved. The Modal worker accepted the key.";
	static final String NOTE_MONEY = "This month's money limit is used up.";
	static final String NOTE_WHICH_MODEL = "Choose which AI model makes the clip first.";
	// The AI models kaggle/ai-trial.py knows, by their number there.
	static final int TRIAL_MODELS = 3;
	static final String NOTE_NO_SCRIPT = "The AI trial cannot be started from this server.";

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
			os.environ.update(RENDER_KEY="@@KEY@@", FFMPEG="ffmpeg", FARM_HOME=home + "/.farm",
			    RENDER_CHROME_FLAGS="--disable-dev-shm-usage --ignore-gpu-blocklist --use-gl=angle --use-angle=gl-egl")
			sh("node cartoon/farm.js setup " + SITE)
			subprocess.run("node cartoon/farm.js work --until-idle @@IDLE@@", shell=True)
			""";

	// Runs on Kaggle for an AI video trial, with the same two places to fill as the worker.
	private static final String TRIAL = script("kaggle/ai-trial.py");

	private final IfWealthRenderCloudDao dao;
	private final IfWealthRenderDao renderDao;
	private final IfWealthCharacterDao characterDao;
	private final KaggleClient kaggle;
	private final ModalClient modal;
	// What an hour of a Modal session costs, in cents, rounded up: the dearer one, which makes AI shots.
	private final int centsHour;
	private final SettingsCipher cipher;
	private final IfRequestContextService requestContextService;
	private final String site;
	private final Executor worker;
	private final AtomicBoolean checking = new AtomicBoolean();
	// The wait before each new try after a removal; a test sets it to nothing.
	long clearWaitMs = 4000;

	@Autowired
	public RenderCloudServiceImple(IfWealthRenderCloudDao dao, IfWealthRenderDao renderDao, IfWealthCharacterDao characterDao, KaggleClient kaggle, ModalClient modal, SettingsCipher cipher,
			IfRequestContextService requestContextService, @Value("${WEALTH_PUBLIC_URL:}") String publicUrl, @Value("${WEALTH_MODAL_CENTS_HOUR:150}") int centsHour) {
		this(dao, renderDao, characterDao, kaggle, modal, centsHour, cipher, requestContextService, publicUrl, Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "render-cloud");
			thread.setDaemon(true);
			return thread;
		}));
	}

	RenderCloudServiceImple(IfWealthRenderCloudDao dao, IfWealthRenderDao renderDao, IfWealthCharacterDao characterDao, KaggleClient kaggle, ModalClient modal, int centsHour, SettingsCipher cipher,
			IfRequestContextService requestContextService, String publicUrl, Executor worker) {
		this.modal = modal;
		this.centsHour = Math.max(1, centsHour);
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
		case "modal-save":
			return modalSave(userId, data);
		case "test":
			return test(userId, data);
		case "trial":
			return trial(userId, data);
		case "stop":
			return stop(userId, data);
		case "remove":
			return remove(userId, data);
		default:
			return result(false, NOTE_UNKNOWN, new LinkedHashMap<>());
		}
	}

	private AiCallResultDto save(String userId, Map<String, Object> data) {
		String account = text(data, "account"), key = text(data, "key"), id = text(data, "id"), person = text(data, "person");
		if (!ACCOUNT.matcher(account).matches() || !KEY.matcher(key).matches()) {
			return view(userId, false, NOTE_FIELDS);
		}
		if (!person.isEmpty() && !PERSON.matcher(person).matches()) {
			return view(userId, false, NOTE_PERSON);
		}
		List<Cloud> all = dao.findByUser(userId);
		Cloud old = target(all, id, account, person);
		if (old == null && !id.isEmpty()) {
			return view(userId, false, NOTE_WHICH);
		}
		if (old == null && all.size() >= MOST) {
			return view(userId, false, NOTE_MOST);
		}
		String whose = !person.isEmpty() ? person : old != null ? old.person() : PERSON_DEFAULT;
		String twice = twice(all, old, account, whose);
		if (twice != null) {
			return view(userId, false, twice);
		}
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
		String name = ownerOf(account, key);
		if (!name.equalsIgnoreCase(account) && twice(all, old, name, whose) != null) {
			return view(userId, false, NOTE_ACCOUNT_TWICE);
		}
		String hint = key.substring(key.length() - 4);
		try {
			if (old == null) {
				dao.insert(userId, name, cipher.encrypt(key), hint, hours(data), video(data), whose);
			} else {
				dao.replace(userId, old.id(), name, cipher.encrypt(key), hint, hours(data), video(data), whose);
			}
		} catch (DuplicateKeyException e) {
			return view(userId, false, NOTE_TWICE);
		}
		return view(userId, true, name.equalsIgnoreCase(account) ? NOTE_SAVED : String.format(NOTE_SAVED_AS, name));
	}

	// The Kaggle user a key belongs to as Kaggle says it, else the name given. The notebook lives under the real name only.
	private String ownerOf(String account, String key) {
		String real = kaggle.owner(account, key);
		return real != null && ACCOUNT.matcher(real).matches() ? real : account;
	}

	// The row a save is for: the one named, else the one with that account, else the only one when no person is named (the screen before several accounts).
	private static Cloud target(List<Cloud> all, String id, String account, String person) {
		for (Cloud cloud : all) {
			if (id.isEmpty() ? cloud.account().equalsIgnoreCase(account) : cloud.id().equals(id)) {
				return cloud;
			}
		}
		return id.isEmpty() && person.isEmpty() && all.size() == 1 ? all.get(0) : null;
	}

	// A note when another of the user's rows has that account or that person, else null.
	private static String twice(List<Cloud> all, Cloud self, String account, String person) {
		for (Cloud other : all) {
			if (self != null && other.id().equals(self.id())) {
				continue;
			}
			if (other.account().equalsIgnoreCase(account)) {
				return NOTE_ACCOUNT_TWICE;
			}
			if (other.person().equalsIgnoreCase(person)) {
				return NOTE_PERSON_TWICE;
			}
		}
		return null;
	}

	// The account a call is for: the one named, or the only one.
	private Cloud pick(String userId, Map<String, Object> data) {
		String id = text(data, "id");
		if (!id.isEmpty()) {
			return ID.matcher(id).matches() ? dao.findOne(userId, id) : null;
		}
		List<Cloud> all = dao.findByUser(userId);
		return all.size() == 1 ? all.get(0) : null;
	}

	private AiCallResultDto none(String userId) {
		return view(userId, false, dao.findByUser(userId).isEmpty() ? NOTE_NO_KEY : NOTE_WHICH);
	}

	// One Modal account: its workspace name and the worker key of the render worker put on it.
	private AiCallResultDto modalSave(String userId, Map<String, Object> data) {
		String account = text(data, "account"), key = text(data, "key"), id = text(data, "id");
		if (!ACCOUNT.matcher(account).matches() || !KEY.matcher(key).matches()) {
			return view(userId, false, NOTE_MODAL_FIELDS);
		}
		List<Cloud> all = dao.findModal(userId);
		Cloud old = all.stream().filter(cloud -> id.isEmpty() || cloud.id().equals(id)).findFirst().orElse(null);
		if (old == null && !all.isEmpty()) {
			return view(userId, false, NOTE_MODAL_MOST);
		}
		if (old != null && old.runSeconds() >= 0) {
			return view(userId, false, say(old, NOTE_BUSY));
		}
		if (!cipher.isConfigured()) {
			return view(userId, false, NOTE_LOCK);
		}
		KaggleClient.Result checked = modal.check(account, key);
		if (checked.answer() != KaggleClient.Answer.OK) {
			return view(userId, false, refusal(checked).replace(KAGGLE_NAME, MODAL_NAME));
		}
		String hint = key.substring(key.length() - 4);
		try {
			if (old == null) {
				dao.insertModal(userId, account, cipher.encrypt(key), hint, money(data), video(data));
			} else {
				dao.replaceModal(userId, old.id(), account, cipher.encrypt(key), hint, money(data), video(data));
			}
		} catch (DuplicateKeyException e) {
			return view(userId, false, NOTE_MODAL_MOST);
		}
		return view(userId, true, NOTE_MODAL_SAVED);
	}

	private AiCallResultDto settings(String userId, Map<String, Object> data) {
		Cloud cloud = pick(userId, data);
		if (cloud == null) {
			return none(userId);
		}
		if (isModal(cloud)) {
			dao.saveMoney(userId, cloud.id(), money(data), video(data));
			return view(userId, true, NOTE_SETTINGS);
		}
		String person = text(data, "person");
		if (person.isEmpty()) {
			person = cloud.person();
		} else if (!PERSON.matcher(person).matches()) {
			return view(userId, false, NOTE_PERSON);
		}
		String twice = twice(dao.findByUser(userId), cloud, cloud.account(), person);
		if (twice != null) {
			return view(userId, false, twice);
		}
		try {
			dao.saveSettings(userId, cloud.id(), hours(data), video(data), person);
		} catch (DuplicateKeyException e) {
			return view(userId, false, NOTE_TWICE);
		}
		return view(userId, true, NOTE_SETTINGS);
	}

	private AiCallResultDto test(String userId, Map<String, Object> data) {
		Cloud cloud = pick(userId, data);
		if (cloud == null) {
			return none(userId);
		}
		String note = start(cloud, WHY_TEST);
		return view(userId, NOTE_STARTED.equals(note), say(cloud, note));
	}

	// Starts a session that makes the waiting AI video trial: on the account named, else on the least used one that is free.
	private AiCallResultDto trial(String userId, Map<String, Object> data) {
		List<Cloud> all = dao.findByUser(userId);
		if (all.isEmpty()) {
			return view(userId, false, NOTE_NO_KEY);
		}
		if (TRIAL.isEmpty()) {
			return view(userId, false, NOTE_NO_SCRIPT);
		}
		if (dao.trialsWaiting(userId) <= 0) {
			return view(userId, false, NOTE_NO_TRIAL);
		}
		int model = data.get("model") instanceof Number number ? number.intValue() : 0;
		if (model < 1 || model > TRIAL_MODELS) {
			return view(userId, false, NOTE_WHICH_MODEL);
		}
		String id = text(data, "id");
		List<Cloud> free = all.stream().filter(cloud -> id.isEmpty() || cloud.id().equals(id))
				.filter(cloud -> cloud.runSeconds() < 0 && !PROBLEM.equals(cloud.state()) && hoursLeft(cloud)).sorted(Comparator.comparingLong(Cloud::usedMinutes)).toList();
		if (free.isEmpty()) {
			return view(userId, false, NOTE_NONE_FREE);
		}
		String note = start(free.get(0), WHY_TRIAL, model);
		boolean started = NOTE_STARTED.equals(note);
		return view(userId, started, started ? NOTE_TRIAL_STARTED : note);
	}

	private AiCallResultDto stop(String userId, Map<String, Object> data) {
		Cloud cloud = pick(userId, data);
		if (cloud == null) {
			return none(userId);
		}
		if (cloud.runSeconds() < 0) {
			return view(userId, false, say(cloud, NOTE_NOT_RUNNING));
		}
		end(cloud, READY, "", ENDED_BY_OWNER);
		return view(userId, true, NOTE_STOPPED);
	}

	private AiCallResultDto remove(String userId, Map<String, Object> data) {
		Cloud cloud = pick(userId, data);
		if (cloud == null) {
			return none(userId);
		}
		if (cloud.runSeconds() >= 0) {
			end(cloud, READY, "", ENDED_BY_OWNER);
		}
		if (cloud.laptopId() != null) {
			renderDao.deleteLaptop(userId, cloud.laptopId());
		}
		dao.delete(userId, cloud.id());
		return view(userId, true, say(cloud, NOTE_REMOVED));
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
		List<Cloud> all;
		try {
			all = dao.findAll();
		} catch (RuntimeException e) {
			LOGGER.error("Online graphics could not be read: " + e.getClass().getSimpleName());
			return;
		}
		Map<String, List<Cloud>> byUser = new LinkedHashMap<>();
		for (Cloud cloud : all) {
			byUser.computeIfAbsent(cloud.userId(), user -> new ArrayList<>()).add(cloud);
		}
		for (Map.Entry<String, List<Cloud>> user : byUser.entrySet()) {
			try {
				share(user.getKey(), user.getValue());
			} catch (RuntimeException e) {
				LOGGER.error("Online graphics check failed: " + e.getClass().getSimpleName());
			}
		}
	}

	// One user's accounts. Open sessions are looked after first; then one more is started for each waiting part that has no session free for it, least used account first.
	private void share(String userId, List<Cloud> mine) {
		long spare = 0;
		List<Cloud> free = new ArrayList<>();
		for (Cloud cloud : mine) {
			try {
				if (cloud.runSeconds() >= 0) {
					// A session that makes an AI trial takes no part.
					spare += watch(cloud) && !rendering(cloud) && !(cloud.laptopId() != null && dao.trialHeld(cloud.laptopId())) ? 1 : 0;
				} else if (STARTING.equals(cloud.state()) || WORKING.equals(cloud.state())) {
					dao.saveState(cloud.id(), READY, cloud.note());
				} else if (READY.equals(cloud.state()) && cloud.video() && hoursLeft(cloud)) {
					free.add(cloud);
				}
			} catch (RuntimeException e) {
				// Not known to be busy: counted as free, so no second session is started for its part.
				spare++;
				LOGGER.error("Online graphics check failed: " + e.getClass().getSimpleName());
			}
		}
		if (free.isEmpty()) {
			return;
		}
		shots(userId, free);
		long need = dao.waiting(userId) - spare;
		// Kaggle is free of charge, so it goes first; Modal takes what is left.
		free.sort(Comparator.comparing(RenderCloudServiceImple::isModal).thenComparingLong(Cloud::usedMinutes));
		for (Cloud cloud : free) {
			if (need <= 0) {
				return;
			}
			try {
				// An account is started only for parts it may take.
				if (dao.waitingFor(userId, cloud.laptopId()) <= 0) {
					continue;
				}
				need -= NOTE_STARTED.equals(start(cloud, WHY_WORK)) ? 1 : 0;
			} catch (RuntimeException e) {
				LOGGER.error("Online graphics start failed: " + e.getClass().getSimpleName());
			}
		}
	}

	// Shots of an AI video go to Modal only; an account started for them takes no video part.
	private void shots(String userId, List<Cloud> free) {
		for (Cloud cloud : List.copyOf(free)) {
			try {
				if (isModal(cloud) && dao.shotsWaiting(userId, cloud.laptopId()) > 0) {
					free.remove(cloud);
					start(cloud, WHY_SHOTS);
				}
			} catch (RuntimeException e) {
				LOGGER.error("Modal start for shots failed: " + e.getClass().getSimpleName());
			}
		}
	}

	@Override
	public ShotMaker shotMaker(String userId) {
		Cloud cloud = dao.findModal(userId).stream().findFirst().orElse(null);
		if (cloud == null) {
			return null;
		}
		boolean left = hoursLeft(cloud);
		return new ShotMaker(cloud.state(), READY.equals(cloud.state()) && cloud.video() && left, left ? cloud.note() == null ? "" : cloud.note() : NOTE_MONEY, cents(cloud), cloud.moneyMax() * 100L);
	}

	private boolean rendering(Cloud cloud) {
		return cloud.laptopId() != null && dao.workingOn(cloud.laptopId()) != null;
	}

	// Looks after an open session; false when it was ended here.
	private boolean watch(Cloud cloud) {
		if (!hoursLeft(cloud)) {
			String used = isModal(cloud) ? NOTE_MONEY : NOTE_HOURS;
			end(cloud, READY, used, used);
			return false;
		}
		long silent = cloud.silentSeconds();
		if (silent >= 0 && silent <= HEARD_SECONDS) {
			if (!WORKING.equals(cloud.state())) {
				dao.saveState(cloud.id(), WORKING, "");
			}
			return true;
		}
		if (isModal(cloud)) {
			return watchModal(cloud, silent);
		}
		if (silent < 0 && cloud.runSeconds() < START_LIMIT_SECONDS) {
			return true;
		}
		// It never called, or it stopped calling: Kaggle says whether the script is still there.
		String key = cipher.decrypt(cloud.keyEnc());
		KaggleClient.Status status = key == null ? null : kaggle.status(cloud.account(), key, SLUG);
		boolean alive = status != null && status.answer() == KaggleClient.Answer.OK && ("running".equals(status.status()) || "queued".equals(status.status()));
		boolean waits = alive && (silent < 0 ? cloud.runSeconds() < QUEUE_LIMIT_SECONDS : silent <= SILENT_LIMIT_SECONDS);
		String failure = waits ? "" : said(status, key == null ? "" : kaggle.log(cloud.account(), key, SLUG));
		if (silent < 0 && alive && cloud.runSeconds() < QUEUE_LIMIT_SECONDS) {
			// Kaggle still has it and has not given a machine yet: the wait goes on, and the owner is told.
			String note = "queued".equals(status.status()) ? NOTE_QUEUED : NOTE_BOOTING;
			if (!note.equals(cloud.note())) {
				dao.saveState(cloud.id(), STARTING, note);
			}
			return true;
		}
		if (silent < 0) {
			String note = cut(NOTE_NOT_STARTED + failure);
			end(cloud, READY, note, note);
			return false;
		}
		if (alive && silent <= SILENT_LIMIT_SECONDS) {
			return true;
		}
		boolean finished = status != null && "complete".equals(status.status());
		String note = finished ? "" : cut(NOTE_SILENT + failure);
		end(cloud, READY, note, finished ? "done" : note);
		return false;
	}

	// A Modal session that is not calling: the worker says whether a machine is still on. One that is off is closed at once, so its minutes stop counting.
	private boolean watchModal(Cloud cloud, long silent) {
		if (silent < 0 && cloud.runSeconds() < MODAL_START_SECONDS) {
			return true;
		}
		String key = cipher.decrypt(cloud.keyEnc());
		boolean idle = key != null && modal.idle(cloud.account(), key);
		if (!idle && (silent < 0 ? cloud.runSeconds() < START_LIMIT_SECONDS : silent <= SILENT_LIMIT_SECONDS)) {
			return true;
		}
		String note = idle && silent >= 0 ? "" : say(cloud, silent < 0 ? NOTE_NOT_STARTED : NOTE_SILENT);
		end(cloud, READY, note, note.isEmpty() ? "done" : note);
		return false;
	}

	// Starts a session; the note says what happened. Only NOTE_STARTED means it started.
	private String start(Cloud cloud, String why) {
		return start(cloud, why, 0);
	}

	// model: the AI model of a trial; 0 for any other session.
	private String start(Cloud cloud, String why, int model) {
		if (cloud.runSeconds() >= 0) {
			return NOTE_RUNNING;
		}
		if (!hoursLeft(cloud)) {
			return isModal(cloud) ? NOTE_MONEY : NOTE_HOURS;
		}
		String key = cipher.decrypt(cloud.keyEnc());
		if (key == null) {
			dao.saveState(cloud.id(), PROBLEM, NOTE_UNREADABLE);
			return NOTE_UNREADABLE;
		}
		boolean trial = WHY_TRIAL.equals(why), shots = WHY_SHOTS.equals(why);
		// A shot marked for the better model needs the larger card, whose minutes count double.
		boolean big = shots && isModal(cloud) && dao.hardShotsWaiting(cloud.userId()) > 0;
		if (!(big ? dao.openRun(cloud.id(), WHY_WORK, BIG_COST_TIMES) : dao.openRun(cloud.id(), trial ? WHY_TEST : shots ? WHY_WORK : why))) {
			return NOTE_RUNNING;
		}
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String renderKey = RenderServiceImple.KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		String hash = SmsServiceImple.hashOf(renderKey), hint = renderKey.substring(renderKey.length() - 4);
		String laptopId = cloud.laptopId(), name = name(cloud);
		if (laptopId == null || !dao.newKey(cloud.userId(), laptopId, name, hash, hint)) {
			laptopId = renderDao.insertLaptop(cloud.userId(), name, hash, hint);
			dao.saveLaptop(cloud.id(), laptopId);
		}
		// Only a trial session may take character work, and only until it ends.
		dao.setDesign(laptopId, trial);
		if (isModal(cloud)) {
			return started(cloud, laptopId, big ? modal.startShotsBig(cloud.account(), key, site, renderKey, SHOTS_IDLE_MINUTES)
					: shots ? modal.startShots(cloud.account(), key, site, renderKey, SHOTS_IDLE_MINUTES) : modal.start(cloud.account(), key, site, renderKey, IDLE_MINUTES));
		}
		String script = (trial ? TRIAL : WORKER).replace("@@SITE@@", site).replace("@@KEY@@", renderKey).replace("@@IDLE@@", String.valueOf(IDLE_MINUTES)).replace("@@MODEL@@", String.valueOf(model));
		// A name saved wrongly is put right here; when another row already has the real name, only this start uses it.
		String account = ownerOf(cloud.account(), key);
		if (!account.equalsIgnoreCase(cloud.account())) {
			try {
				dao.saveAccount(cloud.id(), account);
			} catch (DuplicateKeyException e) {
				LOGGER.warn("Kaggle account name not corrected: another row has it");
			}
		}
		KaggleClient.Result pushed = kaggle.push(account, key, SLUG, TITLE, script);
		if (full(pushed) && cleared(account, key)) {
			// The old sessions in Kaggle's queue went with the notebook; Kaggle may need a moment to free their places.
			for (int i = 0; i < CLEAR_TRIES && full(pushed) && paused(); i++) {
				pushed = kaggle.push(account, key, SLUG, TITLE, script);
			}
		}
		return started(cloud, laptopId, pushed);
	}

	// Removes the notebook with its sessions; Kaggle's words are logged when it will not.
	private boolean cleared(String account, String key) {
		KaggleClient.Result removed = kaggle.delete(account, key, SLUG);
		if (removed == null || removed.answer() != KaggleClient.Answer.OK) {
			LOGGER.warn("Kaggle did not remove the old notebook: " + (removed == null ? "" : removed.answer() + " " + removed.note()));
			return false;
		}
		return true;
	}

	private boolean paused() {
		try {
			Thread.sleep(clearWaitMs);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	// True when Kaggle refuses a start because the account already has its two graphics sessions.
	private static boolean full(KaggleClient.Result pushed) {
		return pushed.answer() == KaggleClient.Answer.REFUSED && pushed.note().toLowerCase().contains("session count");
	}

	// What a start came to: the session goes on, or its key is cut and the reason is kept.
	private String started(Cloud cloud, String laptopId, KaggleClient.Result pushed) {
		if (pushed.answer() == KaggleClient.Answer.OK) {
			dao.saveState(cloud.id(), STARTING, "");
			return NOTE_STARTED;
		}
		String note = say(cloud, refusal(pushed));
		renderDao.revokeLaptop(cloud.userId(), laptopId);
		dao.closeRun(cloud.id(), note, "");
		// A refused key needs the owner; anything else may work at the next try.
		dao.saveState(cloud.id(), pushed.answer() == KaggleClient.Answer.KEY_REFUSED ? PROBLEM : READY, note);
		return note;
	}

	// Ends the open session: its key is cut, so the script on Kaggle stops at its next call, and an unfinished part goes back.
	private void end(Cloud cloud, String state, String note, String endedAs) {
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
			dao.setDesign(cloud.laptopId(), false);
			dao.closeHeldTrial(cloud.laptopId(), NOTE_TRIAL_CUT);
		}
		dao.closeRun(cloud.id(), endedAs, card.length() > 120 ? card.substring(0, 120) : card);
		dao.saveState(cloud.id(), state, note);
		if (isModal(cloud)) {
			// The machine is switched off at once; it costs credit while it is on.
			String key = cipher.decrypt(cloud.keyEnc());
			if (key == null || modal.stop(cloud.account(), key).answer() != KaggleClient.Answer.OK) {
				LOGGER.warn("Modal was not told to stop; its session ends by itself when its key is refused");
			}
		} else if (!"done".equals(endedAs)) {
			// A session that did not finish may still sit in Kaggle's queue and hold one of the account's two places: the notebook is removed with it.
			String key = cipher.decrypt(cloud.keyEnc());
			if (key != null) {
				cleared(cloud.account(), key);
			}
		}
	}

	@Override
	public List<Device> devices(String userId) {
		return both(userId).stream().map(cloud -> new Device(cloud.laptopId() == null ? cloud.id() : cloud.laptopId(), name(cloud),
				cloud.runSeconds() >= 0 && cloud.silentSeconds() >= 0 && cloud.silentSeconds() <= HEARD_SECONDS,
				cloud.runSeconds() >= 0 || (READY.equals(cloud.state()) && cloud.video() && hoursLeft(cloud)))).toList();
	}

	@Override
	public String deviceFor(String userId, String id) {
		for (Cloud cloud : both(userId)) {
			if (id.equals(cloud.laptopId())) {
				return id;
			}
			if (id.equals(cloud.id())) {
				if (cloud.laptopId() != null) {
					return cloud.laptopId();
				}
				// A cut row whose key nobody holds; a session gives it a fresh key when it starts.
				byte[] bytes = new byte[32];
				RANDOM.nextBytes(bytes);
				String unused = RenderServiceImple.KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
				String laptopId = renderDao.insertLaptop(userId, name(cloud), SmsServiceImple.hashOf(unused), unused.substring(unused.length() - 4));
				renderDao.revokeLaptop(userId, laptopId);
				dao.saveLaptop(cloud.id(), laptopId);
				return laptopId;
			}
		}
		return null;
	}

	private AiCallResultDto view(String userId, boolean ok, String note) {
		List<Map<String, Object>> clouds = new ArrayList<>();
		for (Cloud cloud : dao.findByUser(userId)) {
			clouds.add(map(cloud));
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("canLock", cipher.isConfigured());
		data.put("hoursLimit", HOURS_MAX);
		data.put("most", MOST);
		data.put("clouds", clouds);
		List<Map<String, Object>> modals = new ArrayList<>();
		for (Cloud cloud : dao.findModal(userId)) {
			modals.add(map(cloud));
		}
		data.put("modal", modals);
		data.put("moneyLimit", MONEY_MAX);
		// The first one alone, for the screen before several accounts.
		data.put("cloud", clouds.isEmpty() ? null : clouds.get(0));
		return result(ok, note, data);
	}

	private Map<String, Object> map(Cloud cloud) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("id", cloud.id());
		map.put("person", cloud.person());
		map.put("account", cloud.account());
		map.put("hint", cloud.hint());
		map.put("addedAt", cloud.createdAt());
		map.put("hoursMax", cloud.hoursMax());
		map.put("video", cloud.video());
		map.put("state", cloud.runSeconds() >= 0 && READY.equals(cloud.state()) ? STARTING : cloud.state());
		map.put("note", cloud.note());
		map.put("usedMinutes", cloud.usedMinutes());
		map.put("provider", cloud.provider());
		map.put("moneyMax", cloud.moneyMax());
		map.put("monthMinutes", cloud.monthMinutes());
		map.put("usedCents", cents(cloud));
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
		return map;
	}

	// What Kaggle itself says about a script that failed: its word, its message and the script's last printed lines.
	private static String said(KaggleClient.Status status, String log) {
		StringBuilder text = new StringBuilder();
		if (status != null && !status.status().isEmpty()) {
			text.append(" Kaggle says: ").append(status.status()).append(status.failure().isEmpty() ? "" : ", " + status.failure()).append('.');
		} else if (status != null && !status.failure().isEmpty()) {
			text.append(' ').append(status.failure());
		}
		if (log != null && !log.isEmpty()) {
			text.append(" Its last lines: ").append(log);
		}
		return text.toString();
	}

	private static String cut(String note) {
		return note.length() > NOTE_MAX ? note.substring(0, NOTE_MAX) : note;
	}

	// A script kept beside the code; empty when it is not there.
	private static String script(String path) {
		try (InputStream in = RenderCloudServiceImple.class.getClassLoader().getResourceAsStream(path)) {
			return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			return "";
		}
	}

	// Kaggle: hours in 7 days. Modal: this month's money, counted from the minutes its sessions were on.
	private boolean hoursLeft(Cloud cloud) {
		return isModal(cloud) ? cents(cloud) < cloud.moneyMax() * 100L : cloud.usedMinutes() < cloud.hoursMax() * 60L;
	}

	private long cents(Cloud cloud) {
		return (cloud.monthMinutes() * centsHour + 59) / 60;
	}

	private static boolean isModal(Cloud cloud) {
		return MODAL.equals(cloud.provider());
	}

	// The laptop row's name.
	private static String name(Cloud cloud) {
		return isModal(cloud) ? MODAL_NAME : LAPTOP_NAME + cloud.person();
	}

	// A note written for Kaggle, said for the service the account is on.
	private static String say(Cloud cloud, String note) {
		return isModal(cloud) && note != null ? note.replace(KAGGLE_NAME, MODAL_NAME) : note;
	}

	private List<Cloud> both(String userId) {
		List<Cloud> all = new ArrayList<>(dao.findByUser(userId));
		all.addAll(dao.findModal(userId));
		return all;
	}

	private static int money(Map<String, Object> data) {
		int money = data.get("moneyMax") instanceof Number n ? n.intValue() : MONEY_DEFAULT;
		return Math.max(1, Math.min(MONEY_MAX, money));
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
