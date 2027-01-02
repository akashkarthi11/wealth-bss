package com.wealth.bss.serviceimplement;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.AutoDue;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Job;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Upload;
import com.wealth.bss.serviceinterface.IfVideoAutoService;
import com.wealth.bss.serviceinterface.IfVideoPublishService;
import com.wealth.bss.serviceinterface.IfVideoShotService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Takes a planned AI video one step further each time: shots written, clips started, and the joined video uploaded as Private.
// Every step is the owner's own call, so its checks and limits are the same as when the owner presses the button.
@Service
public class VideoAutoServiceImple implements IfVideoAutoService {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoAutoServiceImple.class);

	static final int FAILS_MAX = 3;
	static final String NOTE_WROTE = "Shots written. The clips start in a few minutes.";
	static final String NOTE_MAKING = " clips are here. The rest are being made.";
	static final String NOTE_FAILED = " shots failed three times and wait for you: press Send the failed shots again.";
	static final String NOTE_WAIT = "Waiting: another video is being made.";
	static final String NOTE_DONE = "Done: the video is on YouTube as Private, with its public time.";
	static final String NOTE_GAVE_UP = " Tried three times, so this is switched off. Put it right and switch it on again.";
	static final String NOTE_PROBLEM = "The app could not do this step just now.";

	private final IfWealthVideoShotDao dao;
	private final IfVideoShotService shots;
	private final IfVideoPublishService publish;
	private final Executor worker;
	private final AtomicBoolean running = new AtomicBoolean();

	@Autowired
	public VideoAutoServiceImple(IfWealthVideoShotDao dao, IfVideoShotService shots, IfVideoPublishService publish) {
		this(dao, shots, publish, Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "video-auto");
			thread.setDaemon(true);
			return thread;
		}));
	}

	VideoAutoServiceImple(IfWealthVideoShotDao dao, IfVideoShotService shots, IfVideoPublishService publish, Executor worker) {
		this.dao = dao;
		this.shots = shots;
		this.publish = publish;
		this.worker = worker;
	}

	// A round still running is not started twice.
	@Override
	public void tick() {
		if (!running.compareAndSet(false, true)) {
			return;
		}
		try {
			worker.execute(() -> {
				try {
					for (AutoDue one : dao.findAutoDue()) {
						step(one);
					}
				} catch (RuntimeException e) {
					LOGGER.error("Video auto round failed: " + e.getClass().getSimpleName());
				} finally {
					running.set(false);
				}
			});
		} catch (RuntimeException e) {
			running.set(false);
			LOGGER.error("Video auto round was not started: " + e.getClass().getSimpleName());
		}
	}

	// One video, one step. The thread acts as the video's owner for the step and as nobody after it.
	void step(AutoDue one) {
		RequestHeaderUtil.setUserId(one.userId());
		try {
			next(one);
		} catch (RuntimeException e) {
			LOGGER.error("Video auto step failed: " + e.getClass().getSimpleName());
			ended(one, false, NOTE_PROBLEM);
		} finally {
			RequestHeaderUtil.clear();
		}
	}

	private void next(AutoDue one) {
		String userId = one.userId(), ideaId = one.ideaId();
		Upload upload = dao.findUpload(ideaId);
		if (upload != null && List.of("uploaded", "done").contains(upload.state())) {
			dao.autoStep(ideaId, NOTE_DONE, true, true);
			return;
		}
		if (publish.sending(ideaId)) {
			return;
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("ideaId", ideaId);
		Job job = dao.findJob(userId, ideaId);
		if (job == null) {
			boolean written = !dao.findShots(ideaId).isEmpty();
			AiCallResultDto done = shots.owner(userId, written ? "shots-start" : "shots-write", data);
			// Another video in the making is a wait, not a failure.
			boolean wait = !done.isOk() && VideoShotServiceImple.NOTE_OTHER_JOB.equals(done.getNote());
			ended(one, done.isOk() || wait, wait ? NOTE_WAIT : done.isOk() && !written ? NOTE_WROTE : done.getNote());
			return;
		}
		if ("open".equals(job.status())) {
			List<IfWealthVideoShotDao.Part> parts = dao.findParts(job.id());
			long failed = parts.stream().filter(part -> "waiting".equals(part.state()) && part.tries() >= 3).count();
			long here = parts.stream().filter(part -> "sent".equals(part.state())).count();
			ended(one, true, failed > 0 ? failed + NOTE_FAILED : here + " of " + job.parts() + NOTE_MAKING);
			return;
		}
		// Joined: the app's AI writes the upload texts, and the upload checks them as it does for the owner.
		AiCallResultDto text = publish.owner(userId, "publish-text", data);
		if (!text.isOk()) {
			ended(one, false, text.getNote());
			return;
		}
		Map<String, Object> send = new LinkedHashMap<>(text.getData());
		send.put("ideaId", ideaId);
		AiCallResultDto started = publish.owner(userId, "publish-start", send);
		Object advice = started.getData() == null ? null : started.getData().get("failed");
		ended(one, started.isOk(), started.getNote() + (advice instanceof List<?> list && !list.isEmpty() ? " To put right: " + list : ""));
	}

	// Three failures in a row switch it off, so a step that cannot work is not tried for ever.
	private void ended(AutoDue one, boolean ok, String note) {
		boolean off = !ok && one.fails() + 1 >= FAILS_MAX;
		String said = (note == null ? "" : note) + (off ? NOTE_GAVE_UP : "");
		dao.autoStep(one.ideaId(), said.length() > 300 ? said.substring(0, 300) : said, ok, off);
	}
}
