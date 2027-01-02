package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao.Cloud;
import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.config.KaggleClient;
import com.wealth.bss.config.ModalClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Old sessions Kaggle still holds for the notebook are cleared with the notebook, so they cannot fill the account's two places. All values are made up.
class RenderCloudKaggleClearTest {

	private static final String KAGGLE_KEY = "k".repeat(28) + "wxyz";
	private static final String WORKER_KEY = "w".repeat(36) + "7k1d";
	private static final String MINE = "11111111-1111-4111-8111-111111111111";
	private static final String MODAL_ID = "44444444-4444-4444-8444-444444444444";
	private static final String SLUG = RenderCloudServiceImple.SLUG;
	private static final KaggleClient.Result OK = new KaggleClient.Result(KaggleClient.Answer.OK, "");
	private static final KaggleClient.Result FULL = new KaggleClient.Result(KaggleClient.Answer.REFUSED, "Maximum batch GPU session count of 2 reached.");
	private static final KaggleClient.Result NO = new KaggleClient.Result(KaggleClient.Answer.REFUSED, "Not found");

	private final IfWealthRenderCloudDao dao = mock(IfWealthRenderCloudDao.class);
	private final IfWealthRenderDao renderDao = mock(IfWealthRenderDao.class);
	private final IfWealthCharacterDao characterDao = mock(IfWealthCharacterDao.class);
	private final KaggleClient kaggle = mock(KaggleClient.class);
	private final ModalClient modal = mock(ModalClient.class);
	private final SettingsCipher cipher = mock(SettingsCipher.class);
	private final IfRequestContextService context = mock(IfRequestContextService.class);
	private RenderCloudServiceImple service;

	@BeforeEach
	void setUp() {
		RequestHeaderUtil.setUserId("user");
		when(cipher.isConfigured()).thenReturn(true);
		when(cipher.decrypt("locked")).thenReturn(KAGGLE_KEY);
		when(cipher.decrypt("locked-modal")).thenReturn(WORKER_KEY);
		when(dao.openRun(anyString(), anyString())).thenReturn(true);
		when(dao.waitingFor(anyString(), any())).thenReturn(1);
		when(renderDao.insertLaptop(anyString(), anyString(), anyString(), anyString())).thenReturn("laptop");
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(OK);
		when(kaggle.check(anyString(), anyString())).thenReturn(OK);
		when(kaggle.owner(anyString(), anyString())).thenReturn("");
		when(kaggle.delete(anyString(), anyString(), anyString())).thenReturn(OK);
		when(modal.start(anyString(), anyString(), anyString(), anyString(), anyInt())).thenReturn(OK);
		when(modal.stop(anyString(), anyString())).thenReturn(OK);
		service = new RenderCloudServiceImple(dao, renderDao, characterDao, kaggle, modal, 100, cipher, context, "https://wealth.example", Runnable::run);
		service.clearWaitMs = 0;
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static Cloud cloud(String state, String laptopId, long runSeconds, long silentSeconds) {
		return new Cloud(MINE, "user", "meera-k", "locked", "wxyz", 25, true, state, "", laptopId, "2027-01-01T10:00:00Z", 0, runSeconds, silentSeconds, "Me");
	}

	private static Cloud modalRow(String state, String laptopId, long runSeconds, long silentSeconds) {
		return new Cloud(MODAL_ID, "user", "meera-videos", "locked-modal", "7k1d", 25, true, state, "", laptopId, "2027-01-02T10:00:00Z", 0, runSeconds, silentSeconds, "Me", "modal", 25, 0);
	}

	private void saved(Cloud cloud) {
		when(dao.findByUser("user")).thenReturn(List.of(cloud));
		when(dao.findOne("user", cloud.id())).thenReturn(cloud);
	}

	private AiCallResultDto call(String name) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall(name);
		request.setData(Map.of());
		return service.owner(request);
	}

	@Test
	void aStartRefusedForOldSessionsRemovesTheNotebookAndStartsAgain() {
		saved(cloud("ready", null, -1, -1));
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(FULL, OK);
		assertTrue(call("test").isOk());
		verify(kaggle).delete("meera-k", KAGGLE_KEY, SLUG);
		verify(kaggle, times(2)).push(anyString(), anyString(), anyString(), anyString(), anyString());
		verify(dao).saveState(MINE, "starting", "");
		verify(renderDao, never()).revokeLaptop(anyString(), anyString());
	}

	@Test
	void whenTheNotebookCannotBeRemovedKagglesRefusalIsKept() {
		saved(cloud("ready", null, -1, -1));
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(FULL);
		when(kaggle.delete(anyString(), anyString(), anyString())).thenReturn(NO);
		AiCallResultDto result = call("test");
		assertFalse(result.isOk());
		assertEquals("Kaggle refused: Maximum batch GPU session count of 2 reached.", result.getNote());
		verify(kaggle, times(1)).push(anyString(), anyString(), anyString(), anyString(), anyString());
		verify(renderDao).revokeLaptop("user", "laptop");
	}

	@Test
	void aSlowKaggleIsTriedAgainUntilThePlacesAreFree() {
		saved(cloud("ready", null, -1, -1));
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(FULL, FULL, FULL, OK);
		assertTrue(call("test").isOk());
		verify(kaggle, times(1)).delete(anyString(), anyString(), anyString());
	}

	@Test
	void theScriptGivesChromeTheSettingsToFindTheCardOnLinux() {
		saved(cloud("ready", null, -1, -1));
		call("test");
		verify(kaggle).push(anyString(), anyString(), anyString(), anyString(), contains("--ignore-gpu-blocklist --use-gl=angle --use-angle=gl-egl"));
	}

	@Test
	void theTriesAfterARemovalEnd() {
		saved(cloud("ready", null, -1, -1));
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(FULL);
		assertFalse(call("test").isOk());
		verify(kaggle, times(1)).delete(anyString(), anyString(), anyString());
		verify(kaggle, times(1 + RenderCloudServiceImple.CLEAR_TRIES)).push(anyString(), anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void anyOtherRefusalLeavesTheNotebookAlone() {
		saved(cloud("ready", null, -1, -1));
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Result(KaggleClient.Answer.REFUSED, "GPU quota used"));
		assertFalse(call("test").isOk());
		verify(kaggle, never()).delete(anyString(), anyString(), anyString());
	}

	@Test
	void aSessionTheOwnerStopsTakesItsNotebookOffKaggle() {
		saved(cloud("starting", "laptop", 600, -1));
		assertTrue(call("stop").isOk());
		verify(kaggle).delete("meera-k", KAGGLE_KEY, SLUG);
	}

	@Test
	void aSessionKaggleNeverStartedTakesItsNotebookOffKaggle() {
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 5500, -1)));
		when(kaggle.status("meera-k", KAGGLE_KEY, SLUG)).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "queued", ""));
		service.tick();
		verify(dao).closeRun(MINE, RenderCloudServiceImple.NOTE_NOT_STARTED + " Kaggle says: queued.", "");
		verify(kaggle).delete("meera-k", KAGGLE_KEY, SLUG);
	}

	@Test
	void aFinishedSessionKeepsItsNotebook() {
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 3000, 200)));
		when(kaggle.status(anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "complete", ""));
		service.tick();
		verify(dao).closeRun(MINE, "done", "");
		verify(kaggle, never()).delete(anyString(), anyString(), anyString());
	}

	@Test
	void aNotebookThatCannotBeRemovedStillEndsTheSession() {
		saved(cloud("working", "laptop", 2400, 20));
		when(kaggle.delete(anyString(), anyString(), anyString())).thenReturn(NO);
		assertTrue(call("stop").isOk());
		verify(dao).saveState(MINE, "ready", "");
	}

	@Test
	void aModalSessionNeverTouchesAKaggleNotebook() {
		Cloud row = modalRow("working", "laptop", 2400, 20);
		when(dao.findModal("user")).thenReturn(List.of(row));
		when(dao.findOne("user", MODAL_ID)).thenReturn(row);
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall("stop");
		request.setData(Map.of("id", MODAL_ID));
		assertTrue(service.owner(request).isOk());
		verify(modal).stop("meera-videos", WORKER_KEY);
		verify(kaggle, never()).delete(anyString(), anyString(), anyString());
	}
}
