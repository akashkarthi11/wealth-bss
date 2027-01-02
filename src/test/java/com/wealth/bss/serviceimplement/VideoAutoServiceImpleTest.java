package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthVideoShotDao;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.AutoDue;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Job;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Part;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Shot;
import com.wealth.bss.common.model.dao.IfWealthVideoShotDao.Upload;
import com.wealth.bss.serviceinterface.IfVideoPublishService;
import com.wealth.bss.serviceinterface.IfVideoShotService;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class VideoAutoServiceImpleTest {

	private static final String USER = "user";
	private static final String IDEA = "99999999-2222-3333-4444-555555555555";
	private static final String JOB = "cccccccc-2222-3333-4444-555555555555";

	private final IfWealthVideoShotDao dao = mock(IfWealthVideoShotDao.class);
	private final IfVideoShotService shots = mock(IfVideoShotService.class);
	private final IfVideoPublishService publish = mock(IfVideoPublishService.class);
	private final VideoAutoServiceImple service = new VideoAutoServiceImple(dao, shots, publish, Runnable::run);

	private static AiCallResultDto answer(boolean ok, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setOk(ok);
		result.setNote(note);
		result.setData(new LinkedHashMap<>(data));
		return result;
	}

	private void due(int fails) {
		when(dao.findAutoDue()).thenReturn(List.of(new AutoDue(USER, IDEA, fails)));
	}

	// No step leaves the video's owner behind on the thread.
	@AfterEach
	void nobodyIsLeftSignedIn() {
		assertNull(RequestHeaderUtil.getUserId());
	}

	@Test
	void aVideoWithoutShotsGetsThemWritten() {
		due(0);
		when(dao.findShots(IDEA)).thenReturn(List.of());
		when(shots.owner(eq(USER), eq("shots-write"), any())).thenReturn(answer(true, "12 shots written.", Map.of()));
		service.tick();
		verify(shots).owner(eq(USER), eq("shots-write"), argThat(data -> IDEA.equals(data.get("ideaId"))));
		verify(dao).autoStep(IDEA, VideoAutoServiceImple.NOTE_WROTE, true, false);
	}

	@Test
	void writtenShotsAreStartedAndAnotherVideoInTheMakingIsAWait() {
		due(2);
		when(dao.findShots(IDEA)).thenReturn(List.of(new Shot(1, 5, List.of(), 1, "River", "")));
		when(shots.owner(eq(USER), eq("shots-start"), any())).thenReturn(answer(false, VideoShotServiceImple.NOTE_OTHER_JOB, Map.of()));
		service.tick();
		verify(dao).autoStep(IDEA, VideoAutoServiceImple.NOTE_WAIT, true, false);
		when(shots.owner(eq(USER), eq("shots-start"), any())).thenReturn(answer(true, "Started.", Map.of()));
		service.tick();
		verify(dao).autoStep(IDEA, "Started.", true, false);
		verify(shots, never()).owner(anyString(), eq("shots-write"), any());
	}

	@Test
	void theThirdFailureInARowSwitchesItOff() {
		when(dao.findShots(IDEA)).thenReturn(List.of(new Shot(1, 5, List.of(), 1, "River", "")));
		when(shots.owner(eq(USER), eq("shots-start"), any())).thenReturn(answer(false, "Shiva has no reference image ticked for AI video.", Map.of()));
		due(1);
		service.tick();
		verify(dao).autoStep(IDEA, "Shiva has no reference image ticked for AI video.", false, false);
		due(2);
		service.tick();
		verify(dao).autoStep(eq(IDEA), contains(VideoAutoServiceImple.NOTE_GAVE_UP), eq(false), eq(true));
	}

	@Test
	void whileTheClipsAreMadeItOnlySaysHowFarTheyAre() {
		due(0);
		when(dao.findJob(USER, IDEA)).thenReturn(new Job(JOB, "open", 3, 60, 0, ""));
		when(dao.findParts(JOB)).thenReturn(List.of(new Part(1, "Modal", "sent", 10, 0, ""), new Part(2, "Modal", "rendering", 0, 0, ""), new Part(3, "", "waiting", 0, 0, "")));
		service.tick();
		verify(dao).autoStep(IDEA, "1 of 3" + VideoAutoServiceImple.NOTE_MAKING, true, false);
		when(dao.findParts(JOB)).thenReturn(List.of(new Part(1, "Modal", "sent", 10, 0, ""), new Part(2, "", "waiting", 0, 3, "out of memory"), new Part(3, "", "waiting", 0, 0, "")));
		service.tick();
		verify(dao).autoStep(IDEA, "1" + VideoAutoServiceImple.NOTE_FAILED, true, false);
		verify(shots, never()).owner(anyString(), anyString(), any());
		verify(publish, never()).owner(anyString(), anyString(), any());
	}

	@Test
	void aJoinedVideoIsUploadedWithTheTextsTheAiWrote() {
		due(0);
		when(dao.findJob(USER, IDEA)).thenReturn(new Job(JOB, "joined", 3, 60, 1000, ""));
		when(publish.owner(eq(USER), eq("publish-text"), any())).thenReturn(answer(true, "Written.", Map.of("title", "Three ordinary men", "description", "A story.")));
		when(publish.owner(eq(USER), eq("publish-start"), any())).thenReturn(answer(true, "The upload has started.", Map.of("sending", true)));
		service.tick();
		verify(publish).owner(eq(USER), eq("publish-start"), argThat(data -> IDEA.equals(data.get("ideaId")) && "Three ordinary men".equals(data.get("title")) && "A story.".equals(data.get("description"))));
		verify(dao).autoStep(IDEA, "The upload has started.", true, false);
	}

	@Test
	void textsTheUploadCheckRefusesAreAFailureWithWhatToPutRight() {
		due(0);
		when(dao.findJob(USER, IDEA)).thenReturn(new Job(JOB, "joined", 3, 60, 1000, ""));
		when(publish.owner(eq(USER), eq("publish-text"), any())).thenReturn(answer(true, "Written.", Map.of("title", "T", "description", "D")));
		when(publish.owner(eq(USER), eq("publish-start"), any())).thenReturn(answer(false, "The texts do not pass.", Map.of("failed", List.of("title too short"))));
		service.tick();
		verify(dao).autoStep(IDEA, "The texts do not pass. To put right: [title too short]", false, false);
	}

	@Test
	void aVideoOnItsWayIsLeftAloneAndOneOnYoutubeEndsTheWork() {
		due(0);
		when(publish.sending(IDEA)).thenReturn(true);
		service.tick();
		verify(dao, never()).autoStep(anyString(), anyString(), anyBoolean(), anyBoolean());
		when(dao.findUpload(IDEA)).thenReturn(new Upload("uploaded", "", "made-up-id", ""));
		service.tick();
		verify(dao).autoStep(IDEA, VideoAutoServiceImple.NOTE_DONE, true, true);
		verify(shots, never()).owner(anyString(), anyString(), any());
	}

	@Test
	void aStepThatBreaksIsCountedAndTheRoundGoesOn() {
		due(0);
		when(dao.findUpload(IDEA)).thenThrow(new IllegalStateException("down"));
		service.tick();
		verify(dao).autoStep(IDEA, VideoAutoServiceImple.NOTE_PROBLEM, false, false);
		// The next round starts: the first one is not held as still running.
		service.tick();
		verify(dao, org.mockito.Mockito.times(2)).findAutoDue();
	}
}
