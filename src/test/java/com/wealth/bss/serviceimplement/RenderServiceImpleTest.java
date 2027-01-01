package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;

class RenderServiceImpleTest {

	private static final String KEY = "rk_" + "a".repeat(43);
	private static final String JOB = "11111111-2222-3333-4444-555555555555";
	private static final String IDEA = "99999999-2222-3333-4444-555555555555";

	@TempDir
	Path dir;
	private final IfWealthRenderDao dao = mock(IfWealthRenderDao.class);
	private final LoginRateLimiter limiter = mock(LoginRateLimiter.class);
	private RenderServiceImple service;

	@BeforeEach
	void setUp() {
		when(limiter.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
		when(dao.findByHash(anyString())).thenReturn(new IfWealthRenderDao.Key("laptop", "user", "Laptop B", false, true, "admin"));
		when(dao.holds(JOB, 1, "laptop")).thenReturn(true);
		service = new RenderServiceImple(dao, mock(IfRequestContextService.class), limiter, mock(com.wealth.bss.serviceinterface.IfCharacterService.class),
				mock(com.wealth.bss.common.model.dao.IfWealthCharacterDao.class), dir.toString(), "ffmpeg");
	}

	private static IfWealthRenderDao.Laptop laptopWith(String health) {
		return new IfWealthRenderDao.Laptop("laptop", "Laptop B", "abcd", null, null, null, true, health);
	}

	private AiCallResultDto call(String name, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setKey(KEY);
		request.setCall(name);
		request.setData(data);
		return service.call(request);
	}

	private Map<String, Object> piece(long offset, String text) {
		return Map.of("jobId", JOB, "part", 1, "offset", offset, "bytes", Base64.getEncoder().encodeToString(text.getBytes()));
	}

	@Test
	void videoProgressIsKeptBesideHealthAndSurvivesTheNextReport() {
		when(dao.findLaptops("user")).thenReturn(List.of(laptopWith("{\"os\":\"Windows\"}")));
		assertTrue(call("video-progress", Map.of("text", " 40% · scene 5 ")).isOk());
		verify(dao).saveHealth("laptop", "{\"os\":\"Windows\",\"video\":\"40% · scene 5\"}");
		when(dao.findLaptops("user")).thenReturn(List.of(laptopWith("{\"video\":\"40% · scene 5\"}")));
		assertTrue(call("health", Map.of("os", "Linux", "video", "from health")).isOk());
		verify(dao).saveHealth("laptop", "{\"os\":\"Linux\",\"video\":\"40% · scene 5\"}");
		assertTrue(call("video-progress", Map.of("text", "")).isOk());
		verify(dao).saveHealth("laptop", "{}");
	}

	@Test
	void aCutOrWrongKeyIsRefused() {
		when(dao.findByHash(anyString())).thenReturn(new IfWealthRenderDao.Key("laptop", "user", "Laptop B", true, true, "admin"));
		assertEquals("key_invalid", call("claim", Map.of()).getCode());
		verify(dao, never()).claim(anyString(), anyString(), anyBoolean());
	}

	@Test
	void piecesAreJoinedInPlaceAndAWholePartIsAccepted() throws Exception {
		assertTrue(call("chunk", piece(0, "hello ")).isOk());
		assertTrue(call("chunk", piece(6, "world")).isOk());
		// sent again, it lands on the same place
		assertTrue(call("chunk", piece(6, "world")).isOk());
		byte[] kept = Files.readAllBytes(dir.resolve(JOB).resolve("part-1.mp4"));
		assertArrayEquals("hello world".getBytes(), kept);
		String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(kept));
		assertTrue(call("part-done", Map.of("jobId", JOB, "part", 1, "sha256", sha)).isOk());
		verify(dao).sent(JOB, 1, "laptop", sha, 11L);
	}

	@Test
	void aGapAWrongPrintAndAnotherLaptopsPartAreRefused() {
		assertEquals("refused", call("chunk", piece(5, "late")).getCode());
		assertTrue(call("chunk", piece(0, "abc")).isOk());
		assertEquals("refused", call("part-done", Map.of("jobId", JOB, "part", 1, "sha256", "0".repeat(64))).getCode());
		assertEquals("refused", call("chunk", Map.of("jobId", JOB, "part", 2, "offset", 0, "bytes", "YWJj")).getCode());
		assertEquals("refused", call("chunk", Map.of("jobId", "../../etc", "part", 1, "offset", 0, "bytes", "YWJj")).getCode());
		verify(dao, never()).sent(anyString(), anyInt(), anyString(), anyString(), anyLong());
	}

	@Test
	void aJobKeepsItsSceneAndAClaimReturnsIt() {
		when(dao.insertJob("user", "Drive", 2, 3840, 4, "")).thenReturn(JOB);
		assertTrue(call("job-start", Map.of("title", "Drive", "scene", "<p>s</p>", "parts", 2, "width", 3840, "blur", 4)).isOk());
		when(dao.claim("user", "laptop", false)).thenReturn(1);
		when(dao.findOpenJob("user")).thenReturn(new IfWealthRenderDao.Job(JOB, "Drive", 2, 3840, 4, "open", "", "maker", 0, 0, ""));
		assertEquals("<p>s</p>", call("claim", Map.of()).getData().get("scene"));
		assertEquals("refused", call("job-start", Map.of("title", "x", "scene", "s", "parts", 40, "width", 3840, "blur", 4)).getCode());
		verify(dao).closeOpenJobs(eq("user"), eq("cancelled"));
		when(dao.findParts(JOB)).thenReturn(List.of());
		assertEquals("refused", call("fetch", Map.of("jobId", JOB, "part", 1, "offset", 0)).getCode());
	}

	@Test
	void aJobIsFilmedAtTheAskedRateAndOnlyAProgramThatCanTakesAnotherRate() {
		when(dao.insertJob("user", "Drive", 2, 3840, 4, "")).thenReturn(JOB);
		assertEquals(RenderServiceImple.NOTE_RATE, call("job-start", Map.of("title", "Drive", "scene", "<p>s</p>", "parts", 2, "width", 3840, "blur", 4, "fps", 25)).getNote());
		assertEquals(RenderServiceImple.NOTE_RATE, call("job-start", Map.of("title", "Drive", "scene", "<p>s</p>", "parts", 2, "width", 3840, "blur", 4, "fps", "12")).getNote());
		// a refused start leaves the open video alone
		verify(dao, never()).closeOpenJobs(anyString(), anyString());
		verify(dao, never()).insertJob(anyString(), anyString(), anyInt(), anyInt(), anyInt(), anyString());
		when(dao.jobFps(JOB)).thenReturn(12);
		assertEquals(12, call("job-start", Map.of("title", "Drive", "scene", "<p>s</p>", "parts", 2, "width", 3840, "blur", 4, "fps", 12)).getData().get("fps"));
		// without a rate the job keeps the planned video's own
		assertTrue(call("job-start", Map.of("title", "Drive", "scene", "<p>s</p>", "parts", 2, "width", 3840, "blur", 4)).isOk());
		verify(dao).saveJobFps(JOB, 12);
		when(dao.claim("user", "laptop", true)).thenReturn(1);
		when(dao.findOpenJob("user")).thenReturn(new IfWealthRenderDao.Job(JOB, "Drive", 2, 3840, 4, "open", "", "maker", 0, 0, ""));
		// an older laptop program films only at 60
		assertNull(call("claim", Map.of()).getData().get("part"));
		assertEquals(12, call("claim", Map.of("rates", true)).getData().get("fps"));
	}

	@Test
	void cuttingOrRemovingHandsTheUnfinishedPartBack() {
		AiKeyDto one = new AiKeyDto();
		one.setId(JOB);
		when(dao.releaseParts(any(), eq(JOB))).thenReturn(1);
		when(dao.revokeLaptop(any(), eq(JOB))).thenReturn(true);
		assertEquals(RenderServiceImple.NOTE_CUT + RenderServiceImple.NOTE_HANDED_BACK, service.revoke(one).getNote());
		when(dao.deleteLaptop(any(), eq(JOB))).thenReturn(true);
		assertEquals(RenderServiceImple.NOTE_REMOVED + RenderServiceImple.NOTE_HANDED_BACK, service.remove(one).getNote());
		// the key is cut before the parts go back, and the row is deleted last
		var order = inOrder(dao);
		order.verify(dao).revokeLaptop(any(), eq(JOB));
		order.verify(dao).releaseParts(any(), eq(JOB));
		order.verify(dao).deleteLaptop(any(), eq(JOB));
	}

	private static IfWealthRenderDao.Job job(String status, String joinIn, long sound) {
		return new IfWealthRenderDao.Job(JOB, "Drive", 2, 1920, 4, status, IDEA, joinIn, sound, 0, "");
	}

	private static List<IfWealthRenderDao.Part> parts(String first, String second) {
		return List.of(new IfWealthRenderDao.Part(1, "laptop", "Laptop B", first, 3, "a"), new IfWealthRenderDao.Part(2, "other", "Laptop C", second, 3, "b"));
	}

	private Path inJob(String name, String text) throws Exception {
		Files.createDirectories(dir.resolve(JOB));
		return Files.writeString(dir.resolve(JOB).resolve(name), text);
	}

	private static String sha(String text) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes()));
	}

	private static void until(java.util.function.BooleanSupplier done) throws InterruptedException {
		for (int n = 0; n < 100 && !done.getAsBoolean(); n++) {
			Thread.sleep(50);
		}
		assertTrue(done.getAsBoolean());
	}

	@Test
	void aJobForAPlannedVideoMustBeForTheUsersOwnPlannedVideo() {
		Map<String, Object> start = Map.of("title", "Drive", "scene", "<p>s</p>", "parts", 2, "width", 1920, "blur", 4, "ideaId", IDEA);
		assertEquals(RenderServiceImple.NOTE_IDEA, call("job-start", start).getNote());
		assertEquals(RenderServiceImple.NOTE_IDEA, call("job-start", Map.of("title", "Drive", "scene", "s", "parts", 2, "width", 1920, "blur", 4, "ideaId", "x")).getNote());
		verify(dao, never()).insertJob(anyString(), anyString(), anyInt(), anyInt(), anyInt(), anyString());
		verify(dao, never()).closeOpenJobs(anyString(), anyString());
		when(dao.ownsIdea("user", IDEA)).thenReturn(true);
		when(dao.insertJob("user", "Drive", 2, 1920, 4, IDEA)).thenReturn(JOB);
		when(dao.findJob("user", JOB)).thenReturn(job("open", "app", 0));
		AiCallResultDto made = call("job-start", start);
		assertEquals(JOB, made.getData().get("jobId"));
		assertEquals("app", made.getData().get("joinIn"));
		// an older joined video of the same planned video is dropped
		verify(dao).closeJoined("user", IDEA);
	}

	@Test
	void theSoundArrivesInPiecesAndIsCheckedWhole() throws Exception {
		Map<String, Object> first = Map.of("jobId", JOB, "offset", 0, "bytes", Base64.getEncoder().encodeToString("so".getBytes()));
		assertEquals(RenderServiceImple.NOTE_NO_JOB, call("sound-chunk", first).getNote());
		when(dao.findJob("user", JOB)).thenReturn(job("open", "app", 0));
		when(dao.findParts(JOB)).thenReturn(parts("sent", "rendering"));
		assertEquals(2L, call("sound-chunk", first).getData().get("have"));
		assertEquals("refused", call("sound-chunk", Map.of("jobId", JOB, "offset", 9, "bytes", "YWJj")).getCode());
		assertTrue(call("sound-chunk", Map.of("jobId", JOB, "offset", 2, "bytes", Base64.getEncoder().encodeToString("und".getBytes()))).isOk());
		assertEquals(RenderServiceImple.NOTE_WHOLE, call("sound-done", Map.of("jobId", JOB, "sha256", sha("other"))).getNote());
		verify(dao, never()).saveSound(anyString(), anyLong());
		assertTrue(call("sound-done", Map.of("jobId", JOB, "sha256", sha("sound"))).isOk());
		verify(dao).saveSound(JOB, 5);
		// a job that is no longer open takes no sound
		when(dao.findJob("user", JOB)).thenReturn(job("joined", "app", 5));
		assertEquals("refused", call("sound-chunk", first).getCode());
		assertEquals("refused", call("sound-done", Map.of("jobId", JOB, "sha256", sha("sound"))).getCode());
	}

	@Test
	void theAppJoinsOnceEveryPartAndTheSoundAreHereAndKeepsOnlyTheVideo() throws Exception {
		inJob("part-1.mp4", "one");
		inJob("part-2.mp4", "two");
		inJob("sound.wav", "sound");
		inJob("scene.html", "<p>s</p>");
		List<List<String>> ran = new CopyOnWriteArrayList<>();
		List<String> listed = new CopyOnWriteArrayList<>();
		service.runner = (command, folder) -> {
			ran.add(command);
			listed.add(Files.readString(folder.resolve("parts.txt")));
			Files.writeString(folder.resolve(command.get(command.size() - 1)), "joined video");
			return true;
		};
		when(dao.findJob("user", JOB)).thenReturn(job("open", "app", 5));
		when(dao.findParts(JOB)).thenReturn(parts("sent", "sent"));
		when(dao.saveJoined(JOB, 12)).thenReturn(true);
		assertTrue(call("job", Map.of("jobId", JOB)).isOk());
		verify(dao, timeout(5000)).saveJoined(JOB, 12);
		until(() -> !Files.exists(dir.resolve(JOB).resolve("part-1.mp4")));
		assertEquals(1, ran.size());
		assertEquals("file 'part-1.mp4'\nfile 'part-2.mp4'\n", listed.get(0));
		assertTrue(String.join(" ", ran.get(0)).contains("-c:v copy"));
		assertEquals("ffmpeg", ran.get(0).get(0));
		until(() -> {
			try (var files = Files.list(dir.resolve(JOB))) {
				return files.map(one -> one.getFileName().toString()).toList().equals(List.of("video.mp4"));
			} catch (java.io.IOException e) {
				return false;
			}
		});
		assertEquals("joined video", Files.readString(dir.resolve(JOB).resolve("video.mp4")));
	}

	@Test
	void nothingIsJoinedWhileAPartOrTheSoundIsMissingOrTheMakerJoins() throws Exception {
		inJob("part-1.mp4", "one");
		List<List<String>> ran = new CopyOnWriteArrayList<>();
		service.runner = (command, folder) -> ran.add(command);
		when(dao.findParts(JOB)).thenReturn(parts("sent", "rendering"));
		when(dao.findJob("user", JOB)).thenReturn(job("open", "app", 5));
		call("job", Map.of("jobId", JOB));
		when(dao.findParts(JOB)).thenReturn(parts("sent", "sent"));
		when(dao.findJob("user", JOB)).thenReturn(job("open", "app", 0));
		call("job", Map.of("jobId", JOB));
		when(dao.findJob("user", JOB)).thenReturn(job("open", "maker", 5));
		call("job", Map.of("jobId", JOB));
		when(dao.findJob("user", JOB)).thenReturn(job("joined", "app", 5));
		call("job", Map.of("jobId", JOB));
		Thread.sleep(300);
		assertTrue(ran.isEmpty());
		assertTrue(Files.exists(dir.resolve(JOB).resolve("part-1.mp4")));
	}

	@Test
	void aJoinThatFailsIsTriedThreeTimesThenTheJobSaysSoAndThePartsStay() throws Exception {
		inJob("part-1.mp4", "one");
		inJob("part-2.mp4", "two");
		inJob("sound.wav", "sound");
		List<List<String>> ran = new CopyOnWriteArrayList<>();
		service.runner = (command, folder) -> {
			ran.add(command);
			return false;
		};
		when(dao.findJob("user", JOB)).thenReturn(job("open", "app", 5));
		when(dao.findParts(JOB)).thenReturn(parts("sent", "sent"));
		for (int tries = 1; tries <= RenderServiceImple.JOIN_TRIES; tries++) {
			int want = tries;
			until(() -> {
				call("job", Map.of("jobId", JOB));
				return ran.size() >= want;
			});
		}
		verify(dao, timeout(5000)).saveJoinNote(JOB, RenderServiceImple.NOTE_JOIN_FAILED);
		Thread.sleep(200);
		call("job", Map.of("jobId", JOB));
		Thread.sleep(200);
		assertEquals(RenderServiceImple.JOIN_TRIES, ran.size());
		verify(dao, never()).saveJoined(anyString(), anyLong());
		assertTrue(Files.exists(dir.resolve(JOB).resolve("part-2.mp4")));
		assertFalse(Files.exists(dir.resolve(JOB).resolve("video.mp4")));
	}

	@Test
	void aJoinedVideoIsGivenInPiecesOnlyToItsOwner() throws Exception {
		inJob("video.mp4", "joined video");
		assertEquals(RenderServiceImple.NOTE_NO_VIDEO, call("fetch-video", Map.of("jobId", JOB, "offset", 0)).getNote());
		assertNull(service.videoPiece("user", JOB, 0));
		when(dao.findJob("user", JOB)).thenReturn(job("open", "app", 5));
		assertNull(service.videoPiece("user", JOB, 0));
		when(dao.findJob("user", JOB)).thenReturn(job("joined", "app", 5));
		Map<String, Object> piece = call("fetch-video", Map.of("jobId", JOB, "offset", 7)).getData();
		assertArrayEquals("video".getBytes(), Base64.getDecoder().decode((String) piece.get("bytes")));
		assertEquals(12L, piece.get("size"));
		assertNull(service.videoPiece("user", JOB, 12));
		assertNull(service.videoPiece("user", JOB, -1));
		assertNull(service.videoPiece("someone-else", JOB, 0));
		assertNull(service.videoPiece("user", "../" + JOB, 0));
	}

	@Test
	void joinedVideosNoLongerNeededAreRemovedWithTheirFiles() throws Exception {
		inJob("video.mp4", "joined video");
		when(dao.closeJoined("user", "")).thenReturn(List.of(JOB));
		service.tidy("user", null);
		assertFalse(Files.exists(dir.resolve(JOB)));
	}

	private com.wealth.bss.common.model.dao.IfWealthVideoShotDao aiJob() {
		com.wealth.bss.common.model.dao.IfWealthVideoShotDao shots = mock(com.wealth.bss.common.model.dao.IfWealthVideoShotDao.class);
		when(shots.jobKind(JOB)).thenReturn("ai");
		return shots;
	}

	@Test
	void anAiVideoIsJoinedWithoutSoundAndKeepsItsClips() throws Exception {
		service.setShots(aiJob(), mock(com.wealth.bss.config.VoiceClient.class));
		inJob("part-1.mp4", "one");
		inJob("part-2.mp4", "two");
		List<List<String>> ran = new CopyOnWriteArrayList<>();
		service.runner = (command, folder) -> {
			ran.add(command);
			Files.writeString(folder.resolve(command.get(command.size() - 1)), "joined video");
			return true;
		};
		// joined on the maker laptop by its choices, and no sound: an AI video is joined in the app all the same
		when(dao.findJob("user", JOB)).thenReturn(job("open", "maker", 0));
		when(dao.findParts(JOB)).thenReturn(parts("sent", "sent"));
		when(dao.saveJoined(JOB, 12)).thenReturn(true);
		service.joinIfReady("user", JOB);
		verify(dao, timeout(5000)).saveJoined(JOB, 12);
		until(() -> !Files.exists(dir.resolve(JOB).resolve("parts.txt")));
		assertTrue(ran.get(0).contains("-an"));
		assertFalse(ran.get(0).contains("sound.wav"));
		assertTrue(Files.exists(dir.resolve(JOB).resolve("part-1.mp4")));
		assertTrue(Files.exists(dir.resolve(JOB).resolve("video.mp4")));
		verify(dao, never()).saveJoinNote(anyString(), anyString());
	}

	@Test
	void theVoiceOfAnAiVideoIsLaidUnderItsShotsAndAFailedVoiceLeavesItSilent() throws Exception {
		com.wealth.bss.common.model.dao.IfWealthVideoShotDao shots = aiJob();
		com.wealth.bss.config.VoiceClient voice = mock(com.wealth.bss.config.VoiceClient.class);
		service.setShots(shots, voice);
		inJob("part-1.mp4", "one");
		inJob("part-2.mp4", "two");
		when(shots.findLines(JOB)).thenReturn(List.of(new com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Line(1, 2, "one two three", true, "ta"),
				new com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Line(2, 2, "", true, "ta")));
		short[] samples = new short[24000 * 2];
		for (int i = 4800; i < 24000; i++) {
			samples[i] = (short) (8000 * Math.sin(i / 10.0));
		}
		when(voice.speak(List.of("one two three"), "ta")).thenReturn(new com.wealth.bss.config.VoiceClient.Spoken(samples, 24000));
		List<List<String>> ran = new CopyOnWriteArrayList<>();
		List<Long> sound = new CopyOnWriteArrayList<>();
		service.runner = (command, folder) -> {
			ran.add(command);
			sound.add(Files.exists(folder.resolve("sound.wav")) ? Files.size(folder.resolve("sound.wav")) : -1L);
			Files.writeString(folder.resolve(command.get(command.size() - 1)), "joined video");
			return true;
		};
		when(dao.findJob("user", JOB)).thenReturn(job("open", "app", 0));
		when(dao.findParts(JOB)).thenReturn(parts("sent", "sent"));
		when(dao.saveJoined(JOB, 12)).thenReturn(true);
		service.joinIfReady("user", JOB);
		verify(dao, timeout(5000)).saveJoined(JOB, 12);
		until(() -> !Files.exists(dir.resolve(JOB).resolve("parts.txt")));
		assertTrue(ran.get(0).contains("sound.wav"));
		// four seconds of video: a track of four seconds
		assertEquals(44L + 4 * 24000 * 2, sound.get(0));
		assertFalse(Files.exists(dir.resolve(JOB).resolve("sound.wav")));

		when(voice.speak(any(), anyString())).thenThrow(new com.wealth.bss.config.VoiceClient.VoiceException("The voice service's free limit for today is used up."));
		service.joinIfReady("user", JOB);
		verify(dao, timeout(5000)).saveJoinNote(JOB, RenderServiceImple.NOTE_NO_VOICE + "The voice service's free limit for today is used up.");
		assertEquals(-1L, sound.get(1));
		assertTrue(ran.get(1).contains("-an"));
	}

	@Test
	void aLaptopTakesAShotWithWhatItNeedsAndGivesAFailedOneBack() throws Exception {
		com.wealth.bss.common.model.dao.IfWealthVideoShotDao shots = aiJob();
		service.setShots(shots, null);
		when(shots.claim("user", "laptop")).thenReturn(new com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Claimed(JOB, 1));
		when(dao.findJob("user", JOB)).thenReturn(job("open", "app", 0));
		when(dao.jobFps(JOB)).thenReturn(12);
		when(shots.findIdea("user", IDEA)).thenReturn(new com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Idea(IDEA, "channel", "T", "", "short", "ai_video", 12, 0, false, List.of(), false, "ta", "[]", "", "C"));
		when(shots.findShots(IDEA)).thenReturn(List.of(new com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Shot(1, 4, List.of("arun"), 2, "He walks", "line")));
		inJob("part-1.mp4", "an old half");
		AiCallResultDto taken = call("shot-next", Map.of());
		assertEquals(1, taken.getData().get("part"));
		assertEquals(4, taken.getData().get("seconds"));
		assertEquals(720, taken.getData().get("width"));
		assertEquals(1280, taken.getData().get("height"));
		assertEquals(12, taken.getData().get("fps"));
		assertEquals("He walks", taken.getData().get("action"));
		assertEquals(2, taken.getData().get("form"));
		assertFalse(Files.exists(dir.resolve(JOB).resolve("part-1.mp4")));

		assertTrue(call("shot-progress", Map.of("jobId", JOB, "part", 1, "text", "half way")).isOk());
		verify(shots).progress(JOB, 1, "laptop", "half way");
		assertTrue(call("shot-fail", Map.of("jobId", JOB, "part", 1, "note", "x".repeat(400))).isOk());
		verify(shots).fail(JOB, 1, "laptop", "x".repeat(300));
		assertEquals(RenderServiceImple.NOTE_NOT_YOURS, call("shot-fail", Map.of("jobId", JOB, "part", 2, "note", "no")).getNote());
		assertEquals("unknown_call", call("shot-other", Map.of()).getCode());

		// a shot whose text is gone counts as failed, and nothing is handed out
		when(shots.findShots(IDEA)).thenReturn(List.of());
		assertEquals(RenderServiceImple.NOTE_NOTHING, call("shot-next", Map.of()).getNote());
		verify(shots).fail(JOB, 1, "laptop", RenderServiceImple.NOTE_SHOT_GONE);
	}

	@Test
	void aCartoonCannotBeStartedOverAnAiVideoAndWithoutAiVideosTheShotCallsAreUnknown() {
		assertEquals("unknown_call", call("shot-next", Map.of()).getCode());
		service.setShots(aiJob(), null);
		when(dao.findOpenJob("user")).thenReturn(job("open", "app", 0));
		AiCallResultDto refused = call("job-start", Map.of("title", "a/b", "scene", "<p>s</p>", "parts", 2, "width", 1920, "blur", 4));
		assertEquals(RenderServiceImple.NOTE_AI_BUSY, refused.getNote());
		verify(dao, never()).closeOpenJobs(anyString(), anyString());
	}

	@Test
	void aClipIsReadOnlyFromAnAiJobOfItsOwnerAndOnlyOnceItIsHere() throws Exception {
		service.setShots(aiJob(), null);
		inJob("part-1.mp4", "clip one");
		when(dao.findJob("user", JOB)).thenReturn(job("joined", "app", 0));
		when(dao.findParts(JOB)).thenReturn(parts("sent", "rendering"));
		assertEquals("clip one", new String(Base64.getDecoder().decode((String) service.clipPiece("user", JOB, 1, 0).get("bytes"))));
		assertNull(service.clipPiece("user", JOB, 2, 0));
		assertNull(service.clipPiece("other", JOB, 1, 0));
		assertNull(service.clipPiece("user", JOB, 1, 99));
		service.dropClip(JOB, 1);
		assertNull(service.clipPiece("user", JOB, 1, 0));
	}
}
