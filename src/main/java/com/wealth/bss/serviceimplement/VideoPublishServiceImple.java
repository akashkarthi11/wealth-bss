package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthVideoChannelDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao;
import com.wealth.bss.common.model.dao.IfWealthVideoMakeDao.Video;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Idea;
import com.wealth.bss.config.ExternalApiException;
import com.wealth.bss.config.YoutubeClient;
import com.wealth.bss.serviceinterface.IfAiUploadService;
import com.wealth.bss.serviceinterface.IfRenderService;
import com.wealth.bss.serviceinterface.IfVideoPublishService;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.VideoChannelDto;

// Upload to YouTube from the app: the joined video on the server goes up by the same claim, SEO check, open and finish every AI key uses.
@Service
public class VideoPublishServiceImple implements IfVideoPublishService {

	private static final KarthiLogger LOGGER = new KarthiLogger(VideoPublishServiceImple.class);
	private static final Pattern ID = Pattern.compile("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");
	private static final ObjectMapper JSON = new ObjectMapper();
	static final String BY = "The app";
	// YouTube takes a file in pieces that are a multiple of 256 KB.
	static final int PIECE = 8 * 1024 * 1024;
	static final int TRIES = 5;
	static final int STORY_MAX = 6000;

	static final String NOTE_GONE = "This video is no longer planned.";
	static final String NOTE_NO_VIDEO = "There is no joined video in the app to upload. A video joined on the maker laptop is uploaded from there.";
	static final String NOTE_NO_CHANNEL = "This channel is paused or was not found.";
	static final String NOTE_NO_UPLOADS = "Uploading is not switched on in this app.";
	static final String NOTE_NO_AI = "The app's AI is not set up. Write the title, the description and the tags yourself.";
	static final String NOTE_AI_FAILED = "The app's AI did not give usable texts. Try again in a while, or write them yourself.";
	static final String NOTE_WRITTEN = "Written. Read the texts and change what is wrong before you upload.";
	static final String NOTE_STARTED = "The upload has started. The video goes up as Private, with the public time the app sets.";
	static final String NOTE_RUNNING = "This video is being sent to YouTube just now.";
	static final String NOTE_SENDING = "Sending to YouTube: ";
	static final String NOTE_STOPPED = "The upload stopped: ";
	static final String NOTE_AGAIN = " Press Upload to YouTube again to carry on.";
	static final String NOTE_CLOSED = "YouTube closed this upload. Press Upload to YouTube again.";
	static final String NOTE_RELEASED = "The upload is given up. Nothing is on YouTube.";
	static final String NOTE_UNKNOWN = "There is no such call.";

	private static final String SYSTEM = "You write the YouTube texts of one video. Answer with one JSON object only, no other text.";

	private final IfWealthVideoShotDao dao;
	private final IfWealthVideoMakeDao makeDao;
	private final IfWealthVideoChannelDao channels;
	private final IfRenderService render;
	private final YoutubeClient youtube;
	private final ObjectProvider<IfAiUploadService> uploadParts;
	private final ChatClient chat;
	private IfAiUploadService uploadsGiven;
	// Waits between tries; a test makes it short.
	long pauseMillis = 5000;
	// One file at a time goes to YouTube, on its own thread, so no call waits for it.
	private final ExecutorService sender = Executors.newSingleThreadExecutor(work -> {
		Thread thread = new Thread(work, "video-upload");
		thread.setDaemon(true);
		return thread;
	});
	private final Set<String> sending = ConcurrentHashMap.newKeySet();
	// What the last upload of a planned video ended with, for the screen that waited for it.
	private final Map<String, Map<String, Object>> ended = new ConcurrentHashMap<>();

	@Autowired
	public VideoPublishServiceImple(IfWealthVideoShotDao dao, IfWealthVideoMakeDao makeDao, IfWealthVideoChannelDao channels, IfRenderService render, YoutubeClient youtube,
			ObjectProvider<IfAiUploadService> uploadParts, ObjectProvider<ChatClient.Builder> chat) {
		this.dao = dao;
		this.makeDao = makeDao;
		this.channels = channels;
		this.render = render;
		this.youtube = youtube;
		this.uploadParts = uploadParts;
		ChatClient.Builder builder = chat == null ? null : chat.getIfAvailable();
		this.chat = builder == null ? null : builder.build();
	}

	// For tests: the upload part and the AI are given.
	VideoPublishServiceImple(IfWealthVideoShotDao dao, IfWealthVideoMakeDao makeDao, IfWealthVideoChannelDao channels, IfRenderService render, YoutubeClient youtube, IfAiUploadService uploads,
			ChatClient chat) {
		this.dao = dao;
		this.makeDao = makeDao;
		this.channels = channels;
		this.render = render;
		this.youtube = youtube;
		this.uploadParts = null;
		this.uploadsGiven = uploads;
		this.chat = chat;
	}

	@Override
	public boolean handles(String call) {
		return call != null && call.startsWith("publish-");
	}

	@Override
	public boolean sending(String ideaId) {
		return sending.contains(ideaId);
	}

	// The part that knows the upload calls, among the parts an AI key may use.
	private IfAiUploadService uploads() {
		if (uploadsGiven != null) {
			return uploadsGiven;
		}
		return uploadParts == null ? null : uploadParts.orderedStream().filter(one -> one.handles("open-upload")).findFirst().orElse(null);
	}

	@Override
	public AiCallResultDto owner(String userId, String call, Map<String, Object> data) {
		String ideaId = data.get("ideaId") instanceof String text ? text.trim().toLowerCase(Locale.ROOT) : "";
		if (!ID.matcher(ideaId).matches()) {
			return result(false, NOTE_GONE, new LinkedHashMap<>());
		}
		if ("publish-state".equals(call)) {
			return state(ideaId);
		}
		Idea idea = dao.findIdea(userId, ideaId);
		if (idea == null) {
			return result(false, NOTE_GONE, new LinkedHashMap<>());
		}
		VideoChannelDto channel = channels.findByUser(userId).stream().filter(one -> idea.channelId().equals(one.getId()) && one.isActive()).findFirst().orElse(null);
		if (channel == null) {
			return result(false, NOTE_NO_CHANNEL, new LinkedHashMap<>());
		}
		switch (call) {
		case "publish-text":
			return text(idea, channel);
		case "publish-start":
			return start(userId, idea, channel, data);
		case "publish-stop":
			return stop(userId, idea, channel);
		default:
			return result(false, NOTE_UNKNOWN, new LinkedHashMap<>());
		}
	}

	// How the upload of a planned video stands: being sent, or what it ended with.
	private AiCallResultDto state(String ideaId) {
		Map<String, Object> data = new LinkedHashMap<>(ended.getOrDefault(ideaId, Map.of()));
		boolean running = sending.contains(ideaId);
		IfWealthVideoShotDao.Upload upload = dao.findUpload(ideaId);
		data.put("sending", running);
		data.put("note", running || !data.containsKey("note") ? upload == null ? "" : upload.note() : data.get("note"));
		return result(true, "", data);
	}

	// The app's AI writes the title, the description, the tags and the thumbnail words, in each language of the channel.
	private AiCallResultDto text(Idea idea, VideoChannelDto channel) {
		if (chat == null) {
			return result(false, NOTE_NO_AI, new LinkedHashMap<>());
		}
		try {
			String answer = chat.prompt().system(SYSTEM).user(prompt(idea, channel)).call().content();
			int from = answer == null ? -1 : answer.indexOf('{'), to = answer == null ? -1 : answer.lastIndexOf('}');
			JsonNode read = from < 0 || to <= from ? JSON.createObjectNode() : JSON.readTree(answer.substring(from, to + 1));
			String title = read.path("title").asText("").trim();
			if (title.isEmpty() || read.path("description").asText("").isBlank()) {
				return result(false, NOTE_AI_FAILED, new LinkedHashMap<>());
			}
			Map<String, Object> data = new LinkedHashMap<>();
			data.put("title", title);
			data.put("description", read.path("description").asText("").trim());
			List<String> tags = new ArrayList<>();
			read.path("tags").forEach(one -> tags.add(one.asText("").replace(",", " ").trim()));
			data.put("tags", tags.stream().filter(one -> !one.isEmpty()).distinct().limit(13).toList());
			data.put("thumbnailText", read.path("thumbnailText").asText("").trim());
			Map<String, Object> texts = new LinkedHashMap<>();
			for (String code : channel.getLanguages().subList(Math.min(1, channel.getLanguages().size()), channel.getLanguages().size())) {
				JsonNode other = read.path("texts").path(code);
				if (!other.path("title").asText("").isBlank()) {
					texts.put(code, Map.of("title", other.path("title").asText("").trim(), "description", other.path("description").asText("").trim()));
				}
			}
			data.put("texts", texts);
			return result(true, NOTE_WRITTEN, data);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Upload texts failed: " + e.getClass().getSimpleName());
			return result(false, NOTE_AI_FAILED, new LinkedHashMap<>());
		}
	}

	static String prompt(Idea idea, VideoChannelDto channel) {
		List<String> languages = channel.getLanguages().isEmpty() ? List.of("en") : channel.getLanguages();
		String first = VideoShotServiceImple.LANGUAGES.getOrDefault(languages.get(0), "English");
		StringBuilder text = new StringBuilder();
		text.append("Channel: ").append(channel.getTitle()).append(channel.getTopic() == null || channel.getTopic().isBlank() ? "" : " (" + cut(channel.getTopic(), 300) + ")").append('\n');
		text.append("Video title as planned: ").append(idea.title()).append('\n');
		text.append("Story:\n").append(idea.story().isBlank() ? "(none)" : cut(idea.story(), STORY_MAX)).append("\n\n");
		text.append("Write in ").append(first).append(":\n");
		text.append("- \"title\": at most 65 characters, the main search words first, not in capitals, no !! or ??.\n");
		text.append("- \"description\": 3 to 6 short paragraphs; its first line repeats at least two words of the title; it ends with 3 or 4 hashtags; no list of tags; no < or >; ");
		text.append("no promise of a result and no advice to buy or sell.\n");
		text.append("- \"tags\": 8 to 13 search phrases of 2 to 30 characters, no commas, none twice.\n");
		text.append("- \"thumbnailText\": 3 to 5 large words for the thumbnail that add to the title, not repeat it.\n");
		if (languages.size() > 1) {
			text.append("- \"texts\": the title and the description again, by the same rules, for each of these language codes: ").append(String.join(", ", languages.subList(1, languages.size()))).append(".\n");
		}
		text.append("Answer: {\"title\":\"...\",\"description\":\"...\",\"tags\":[\"...\"],\"thumbnailText\":\"...\",\"texts\":{\"en\":{\"title\":\"...\",\"description\":\"...\"}}}");
		return text.toString();
	}

	// Claim, SEO check and open are done here and now; the file then goes up on its own thread.
	private AiCallResultDto start(String userId, Idea idea, VideoChannelDto channel, Map<String, Object> data) {
		IfAiUploadService uploads = uploads();
		if (uploads == null) {
			return result(false, NOTE_NO_UPLOADS, new LinkedHashMap<>());
		}
		Video video = makeDao.findVideo(userId, idea.id());
		Path file = video == null || video.jobId().isEmpty() ? null : render.videoFile(userId, video.jobId());
		if (file == null) {
			return result(false, NOTE_NO_VIDEO, new LinkedHashMap<>());
		}
		if (!sending.add(idea.id())) {
			return result(true, NOTE_RUNNING, new LinkedHashMap<>());
		}
		boolean handed = false;
		try {
			IfAiUploadService.Caller caller = new IfAiUploadService.Caller(null, BY, userId, channel);
			AiCallResultDto claimed = uploads.handle(caller, request("claim", idea.id(), Map.of()));
			if (claimed == null || !claimed.isOk()) {
				return result(false, claimed == null ? NOTE_NO_UPLOADS : claimed.getNote(), new LinkedHashMap<>());
			}
			IfWealthVideoShotDao.Upload upload = dao.findUpload(idea.id());
			// An upload that was already opened carries on with the texts it has.
			if (upload == null || !"open".equals(upload.state())) {
				Map<String, Object> texts = new LinkedHashMap<>();
				for (String name : List.of("title", "description", "tags", "thumbnailText", "texts")) {
					if (data.get(name) != null) {
						texts.put(name, data.get(name));
					}
				}
				AiCallResultDto checked = uploads.handle(caller, request("seo-check", idea.id(), texts));
				if (checked == null || !checked.isOk() || !Boolean.TRUE.equals(checked.getData().get("pass"))) {
					Map<String, Object> out = new LinkedHashMap<>();
					if (checked != null && checked.getData() != null) {
						out.put("failed", checked.getData().getOrDefault("failed", List.of()));
						out.put("advice", checked.getData().getOrDefault("advice", List.of()));
					}
					return result(false, checked == null ? NOTE_NO_UPLOADS : checked.getNote(), out);
				}
			}
			long size = Files.size(file);
			Map<String, Object> asked = new LinkedHashMap<>();
			asked.put("fileType", "video/mp4");
			asked.put("bytes", size);
			AiCallResultDto opened = uploads.handle(caller, request("open-upload", idea.id(), asked));
			String address = opened != null && opened.isOk() && opened.getData().get("uploadAddress") instanceof String text ? text : null;
			if (address == null) {
				return result(false, opened == null ? NOTE_NO_UPLOADS : opened.getNote(), new LinkedHashMap<>());
			}
			ended.remove(idea.id());
			dao.saveUploadNote(idea.id(), NOTE_SENDING + "0%");
			sender.execute(() -> send(uploads, caller, idea.id(), file, address, size));
			handed = true;
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("sending", true);
			out.put("publicAtIndia", opened.getData().get("publicAtIndia"));
			return result(true, NOTE_STARTED + (opened.getNote() != null && opened.getNote().contains("AI mark") ? " " + opened.getNote().substring(opened.getNote().indexOf("The AI mark")) : ""), out);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Upload start failed: " + e.getClass().getSimpleName());
			return result(false, "The app could not start the upload just now. Try again in a while.", new LinkedHashMap<>());
		} finally {
			if (!handed) {
				sending.remove(idea.id());
			}
		}
	}

	// Sends the file piece by piece from where YouTube says it is, then finishes the upload as every maker does.
	void send(IfAiUploadService uploads, IfAiUploadService.Caller caller, String ideaId, Path file, String address, long size) {
		Map<String, Object> end = new LinkedHashMap<>();
		try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
			YoutubeClient.Sent at = youtube.send(address, new byte[0], 0, size);
			int errors = 0;
			int said = -1;
			while (at.state() == YoutubeClient.Session.State.WAITING) {
				byte[] bytes = new byte[(int) Math.min(PIECE, size - at.have())];
				in.seek(at.have());
				in.readFully(bytes);
				int percent = (int) (at.have() * 100 / Math.max(1, size));
				if (percent != said) {
					dao.saveUploadNote(ideaId, NOTE_SENDING + percent + "%");
					said = percent;
				}
				try {
					at = youtube.send(address, bytes, at.have(), size);
					errors = 0;
				} catch (ExternalApiException e) {
					if (++errors > TRIES) {
						throw e;
					}
					Thread.sleep(pauseMillis * errors);
					at = youtube.send(address, new byte[0], 0, size);
				}
			}
			if (at.state() == YoutubeClient.Session.State.GONE) {
				end.put("ok", false);
				end.put("note", NOTE_CLOSED);
			} else {
				Map<String, Object> asked = new LinkedHashMap<>();
				asked.put("videoId", at.videoId());
				asked.put("thumbnailType", "none");
				asked.put("captions", List.of());
				AiCallResultDto finished = uploads.handle(caller, request("finish", ideaId, asked));
				boolean ok = finished != null && finished.isOk();
				end.put("ok", ok);
				end.put("note", ok ? "On YouTube as Private. It goes public on " + finished.getData().get("publicAtIndia") + " (India time)." : NOTE_STOPPED + (finished == null ? "" : finished.getNote()) + NOTE_AGAIN);
				if (ok) {
					end.put("link", finished.getData().get("link"));
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			end.put("ok", false);
			end.put("note", NOTE_STOPPED + "the app was restarted." + NOTE_AGAIN);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Upload send failed: " + e.getClass().getSimpleName());
			end.put("ok", false);
			end.put("note", NOTE_STOPPED + (e instanceof ExternalApiException ? "YouTube did not take the file." : "the file could not be read.") + NOTE_AGAIN);
		} finally {
			try {
				dao.saveUploadNote(ideaId, String.valueOf(end.getOrDefault("note", "")));
			} catch (RuntimeException e) {
				LOGGER.error("Upload note failed: " + e.getClass().getSimpleName());
			}
			ended.put(ideaId, end);
			sending.remove(ideaId);
		}
	}

	// Gives the app's own upload up while nothing is on YouTube.
	private AiCallResultDto stop(String userId, Idea idea, VideoChannelDto channel) {
		IfAiUploadService uploads = uploads();
		if (uploads == null) {
			return result(false, NOTE_NO_UPLOADS, new LinkedHashMap<>());
		}
		if (sending.contains(idea.id())) {
			return result(false, NOTE_RUNNING, new LinkedHashMap<>());
		}
		AiCallResultDto released = uploads.handle(new IfAiUploadService.Caller(null, BY, userId, channel), request("release", idea.id(), Map.of()));
		boolean ok = released != null && released.isOk();
		if (ok) {
			ended.remove(idea.id());
		}
		return result(ok, ok ? NOTE_RELEASED : released == null ? NOTE_NO_UPLOADS : released.getNote(), new LinkedHashMap<>());
	}

	private static AiCallRequestDto request(String call, String ideaId, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall(call);
		request.setIdeaId(ideaId);
		request.setData(new LinkedHashMap<>(data));
		return request;
	}

	private static String cut(String text, int max) {
		return text == null ? "" : text.length() > max ? text.substring(0, max) : text;
	}

	private static AiCallResultDto result(boolean ok, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall("publish");
		result.setOk(ok);
		result.setCode(ok ? "ok" : "refused");
		result.setNote(note == null ? "" : note);
		result.setData(data);
		return result;
	}
}
