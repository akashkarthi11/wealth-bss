package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.config.AgnesClient;

class AgnesTrialRunnerTest {

	private static final String ID = "11111111-2222-3333-4444-555555555555";
	private static final byte[] PICTURE = { 1, 2, 3 };
	private static final byte[] CLIP = { 0, 0, 0, 24, 'f', 't', 'y', 'p' };

	private final IfWealthCharacterDao dao = mock(IfWealthCharacterDao.class);
	private final AgnesClient agnes = mock(AgnesClient.class);
	private final AgnesTrialRunner runner = new AgnesTrialRunner(dao, agnes, 1L, 3);

	@Test
	void aFinishedClipIsKeptAsClipOneAndTheTrialIsDone() {
		when(agnes.model()).thenReturn("agnes-video-2.5-flash");
		when(agnes.make(anyString(), startsWith("data:image/jpeg;base64,"), anyInt())).thenReturn(new AgnesClient.Made(true, "vid_1", ""));
		when(agnes.now("vid_1")).thenReturn(new AgnesClient.Now("processing", "", "{}"), new AgnesClient.Now("completed", "https://files.example.com/clip.mp4", "{}"));
		when(agnes.fetch(eq("https://files.example.com/clip.mp4"), anyLong())).thenReturn(CLIP);
		runner.make(ID, "image/jpeg", PICTURE);
		verify(dao).serviceTrialProgress(ID, "Agnes AI is making the clip (processing)");
		verify(dao).saveTrialClip(ID, 1, CLIP);
		ArgumentCaptor<String> result = ArgumentCaptor.forClass(String.class);
		verify(dao).finishServiceTrial(eq(ID), eq("done"), contains("Agnes AI"), result.capture());
		assertTrue(result.getValue().contains("\"software\":\"Agnes AI\""));
		assertTrue(result.getValue().contains("\"n\":1"));
	}

	@Test
	void aRefusedRequestFailsTheTrialWithAgnessWords() {
		when(agnes.make(anyString(), anyString(), anyInt())).thenReturn(new AgnesClient.Made(false, "", "400 unknown field image"));
		runner.make(ID, "image/jpeg", PICTURE);
		verify(dao).finishServiceTrial(eq(ID), eq("failed"), contains("400 unknown field image"), eq("{}"));
		verify(dao, never()).saveTrialClip(anyString(), anyInt(), any());
	}

	@Test
	void aFullQueueIsAskedAgainUntilAgnesTakesIt() {
		when(agnes.make(anyString(), anyString(), anyInt())).thenReturn(new AgnesClient.Made(false, "", "503 queue full", true), new AgnesClient.Made(false, "", "503 queue full", true),
				new AgnesClient.Made(true, "vid_1", ""));
		when(agnes.now("vid_1")).thenReturn(new AgnesClient.Now("completed", "https://files.example.com/clip.mp4", "{}"));
		when(agnes.fetch(anyString(), anyLong())).thenReturn(CLIP);
		runner.make(ID, "image/jpeg", PICTURE);
		verify(dao).serviceTrialProgress(ID, "Agnes AI's queue is full; asking again (2)");
		verify(dao).finishServiceTrial(eq(ID), eq("done"), anyString(), anyString());
	}

	@Test
	void noClipInTimeFailsTheTrialWithTheLastAnswer() {
		when(agnes.make(anyString(), anyString(), anyInt())).thenReturn(new AgnesClient.Made(true, "vid_1", ""));
		when(agnes.now("vid_1")).thenReturn(new AgnesClient.Now("processing", "", "{\"status\":\"processing\"}"));
		runner.make(ID, "image/jpeg", PICTURE);
		verify(dao).finishServiceTrial(eq(ID), eq("failed"), contains("gave no clip"), eq("{}"));
	}

	@Test
	void aClipThatCannotBeFetchedFailsTheTrial() {
		when(agnes.make(anyString(), anyString(), anyInt())).thenReturn(new AgnesClient.Made(true, "vid_1", ""));
		when(agnes.now("vid_1")).thenReturn(new AgnesClient.Now("completed", "https://files.example.com/clip.mp4", "{}"));
		when(agnes.fetch(anyString(), anyLong())).thenReturn(null);
		runner.make(ID, "image/jpeg", PICTURE);
		verify(dao).finishServiceTrial(eq(ID), eq("failed"), contains("could not be fetched"), eq("{}"));
	}
}
