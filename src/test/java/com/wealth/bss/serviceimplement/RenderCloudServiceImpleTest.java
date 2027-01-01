package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao.Cloud;
import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.config.KaggleClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class RenderCloudServiceImpleTest {

	// Made-up values; no real Kaggle key is used anywhere in the tests.
	private static final String KAGGLE_KEY = "k".repeat(28) + "wxyz";
	private static final KaggleClient.Result OK = new KaggleClient.Result(KaggleClient.Answer.OK, "");

	private final IfWealthRenderCloudDao dao = mock(IfWealthRenderCloudDao.class);
	private final IfWealthRenderDao renderDao = mock(IfWealthRenderDao.class);
	private final IfWealthCharacterDao characterDao = mock(IfWealthCharacterDao.class);
	private final KaggleClient kaggle = mock(KaggleClient.class);
	private final SettingsCipher cipher = mock(SettingsCipher.class);
	private final IfRequestContextService context = mock(IfRequestContextService.class);
	private RenderCloudServiceImple service;

	@BeforeEach
	void setUp() {
		RequestHeaderUtil.setUserId("user");
		when(cipher.isConfigured()).thenReturn(true);
		when(cipher.encrypt(KAGGLE_KEY)).thenReturn("locked");
		when(cipher.decrypt("locked")).thenReturn(KAGGLE_KEY);
		when(dao.openRun(anyString(), anyString())).thenReturn(true);
		when(renderDao.insertLaptop(anyString(), anyString(), anyString(), anyString())).thenReturn("laptop");
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(OK);
		service = new RenderCloudServiceImple(dao, renderDao, characterDao, kaggle, cipher, context, "https://wealth.example", Runnable::run);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static Cloud cloud(String state, String laptopId, long usedMinutes, long runSeconds, long silentSeconds) {
		return new Cloud("cloud", "user", "meera-k", "locked", "wxyz", 25, true, state, "", laptopId, "2027-01-01T10:00:00Z", usedMinutes, runSeconds, silentSeconds);
	}

	private AiCallResultDto call(String name, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall(name);
		request.setData(data);
		return service.owner(request);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> shown(AiCallResultDto result) {
		return (Map<String, Object>) result.getData().get("cloud");
	}

	@Test
	void everyCallNeedsTheVideoIdeasMenu() {
		doThrow(new KarthiException(BaseError.INVALID_REQUEST)).when(context).requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		try {
			call("view", Map.of());
			assertTrue(false, "the call went through");
		} catch (KarthiException e) {
			verify(dao, never()).find(anyString());
		}
	}

	@Test
	void theViewNeverCarriesTheKey() {
		when(dao.find("user")).thenReturn(cloud("ready", null, 90, -1, -1));
		AiCallResultDto result = call("view", Map.of());
		assertTrue(result.isOk());
		assertEquals("meera-k", shown(result).get("account"));
		assertEquals("wxyz", shown(result).get("hint"));
		assertEquals(90L, shown(result).get("usedMinutes"));
		assertFalse(result.getData().toString().contains("locked"));
		assertFalse(result.getData().toString().contains(KAGGLE_KEY));
	}

	@Test
	void aUserWithNoKeySeesAnEmptyBox() {
		AiCallResultDto result = call("view", Map.of());
		assertTrue(result.isOk());
		assertNull(shown(result));
		assertEquals(30, result.getData().get("hoursLimit"));
	}

	@Test
	void aKeyKaggleAcceptsIsSavedLockedWithItsLastFourLetters() {
		when(kaggle.check("meera-k", KAGGLE_KEY)).thenReturn(OK);
		AiCallResultDto result = call("save", Map.of("account", " meera-k ", "key", KAGGLE_KEY, "hoursMax", 99, "video", true));
		assertTrue(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_SAVED, result.getNote());
		verify(dao).save("user", "meera-k", "locked", "wxyz", 30, true);
	}

	@Test
	void aKeyKaggleRefusesIsNotSaved() {
		when(kaggle.check("meera-k", KAGGLE_KEY)).thenReturn(new KaggleClient.Result(KaggleClient.Answer.KEY_REFUSED, ""));
		AiCallResultDto result = call("save", Map.of("account", "meera-k", "key", KAGGLE_KEY));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_KEY_REFUSED, result.getNote());
		verify(dao, never()).save(anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean());
	}

	@Test
	void aBadNameOrKeyNeverReachesKaggle() {
		assertEquals(RenderCloudServiceImple.NOTE_FIELDS, call("save", Map.of("account", "a b", "key", KAGGLE_KEY)).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_FIELDS, call("save", Map.of("account", "meera-k", "key", "short")).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_FIELDS, call("save", Map.of("account", "meera-k", "key", KAGGLE_KEY + " extra words")).getNote());
		verify(kaggle, never()).check(anyString(), anyString());
	}

	@Test
	void noKeyIsSavedWhenTheServerCannotLockIt() {
		when(cipher.isConfigured()).thenReturn(false);
		AiCallResultDto result = call("save", Map.of("account", "meera-k", "key", KAGGLE_KEY));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_LOCK, result.getNote());
		verify(kaggle, never()).check(anyString(), anyString());
		verify(dao, never()).save(anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean());
	}

	@Test
	void theKeyCannotBeReplacedWhileKaggleWorks() {
		when(dao.find("user")).thenReturn(cloud("working", "laptop", 0, 600, 20));
		assertEquals(RenderCloudServiceImple.NOTE_BUSY, call("save", Map.of("account", "meera-k", "key", KAGGLE_KEY)).getNote());
		verify(kaggle, never()).check(anyString(), anyString());
	}

	@Test
	void aTestStartsKaggleWithAFreshRenderKeyThatIsStoredOnlyAsAHash() {
		when(dao.find("user")).thenReturn(cloud("ready", null, 0, -1, -1));
		AiCallResultDto result = call("test", Map.of());
		assertTrue(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_STARTED, result.getNote());
		ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class), script = ArgumentCaptor.forClass(String.class);
		verify(dao).openRun("cloud", "test");
		verify(renderDao).insertLaptop(eq("user"), eq(RenderCloudServiceImple.LAPTOP_NAME), hash.capture(), anyString());
		verify(dao).saveLaptop("cloud", "laptop");
		verify(kaggle).push(eq("meera-k"), eq(KAGGLE_KEY), eq(RenderCloudServiceImple.SLUG), anyString(), script.capture());
		verify(dao).saveState("cloud", "starting", "");
		java.util.regex.Matcher key = java.util.regex.Pattern.compile("RENDER_KEY=\"(rk_[A-Za-z0-9_-]{43})\"").matcher(script.getValue());
		assertTrue(key.find());
		assertEquals(SmsServiceImple.hashOf(key.group(1)), hash.getValue());
		assertTrue(script.getValue().contains("SITE = \"https://wealth.example\""));
		assertTrue(script.getValue().contains("work --until-idle 10"));
		assertFalse(script.getValue().contains("@@"));
		assertFalse(script.getValue().contains(KAGGLE_KEY));
	}

	@Test
	void theSecondSessionReusesTheLaptopRowWithANewKey() {
		when(dao.find("user")).thenReturn(cloud("ready", "laptop", 0, -1, -1));
		when(dao.newKey(eq("user"), eq("laptop"), anyString(), anyString())).thenReturn(true);
		assertTrue(call("test", Map.of()).isOk());
		verify(renderDao, never()).insertLaptop(anyString(), anyString(), anyString(), anyString());
		verify(dao, never()).saveLaptop(anyString(), anyString());
	}

	@Test
	void aStartKaggleRefusesCutsTheNewKeyAndClosesTheSession() {
		when(dao.find("user")).thenReturn(cloud("ready", null, 0, -1, -1));
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Result(KaggleClient.Answer.REFUSED, "GPU quota used"));
		AiCallResultDto result = call("test", Map.of());
		assertFalse(result.isOk());
		assertEquals("Kaggle refused: GPU quota used", result.getNote());
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(dao).closeRun("cloud", "Kaggle refused: GPU quota used", "");
		verify(dao).saveState("cloud", "ready", "Kaggle refused: GPU quota used");
	}

	@Test
	void aRefusedKeyAtStartNeedsTheOwner() {
		when(dao.find("user")).thenReturn(cloud("ready", null, 0, -1, -1));
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Result(KaggleClient.Answer.KEY_REFUSED, ""));
		assertFalse(call("test", Map.of()).isOk());
		verify(dao).saveState("cloud", "problem", RenderCloudServiceImple.NOTE_KEY_REFUSED);
	}

	@Test
	void nothingStartsWhenTheWeekIsUsedUpOrASessionIsOpen() {
		when(dao.find("user")).thenReturn(cloud("ready", null, 25 * 60, -1, -1));
		assertEquals(RenderCloudServiceImple.NOTE_HOURS, call("test", Map.of()).getNote());
		when(dao.find("user")).thenReturn(cloud("working", "laptop", 0, 300, 10));
		assertEquals(RenderCloudServiceImple.NOTE_RUNNING, call("test", Map.of()).getNote());
		verify(kaggle, never()).push(anyString(), anyString(), anyString(), anyString(), anyString());
		verify(dao, never()).openRun(anyString(), anyString());
	}

	@Test
	void aSavedKeyTheServerCannotReadAsksForItAgain() {
		when(dao.find("user")).thenReturn(cloud("ready", null, 0, -1, -1));
		when(cipher.decrypt("locked")).thenReturn(null);
		assertEquals(RenderCloudServiceImple.NOTE_UNREADABLE, call("test", Map.of()).getNote());
		verify(dao).saveState("cloud", "problem", RenderCloudServiceImple.NOTE_UNREADABLE);
		verify(dao, never()).openRun(anyString(), anyString());
	}

	@Test
	void stopCutsTheKeyGivesThePartBackAndKeepsTheCardName() {
		when(dao.find("user")).thenReturn(cloud("working", "laptop", 40, 2400, 20));
		when(dao.laptopHealth("laptop")).thenReturn("{\"gpu\":\"Tesla T4\"}");
		AiCallResultDto result = call("stop", Map.of());
		assertTrue(result.isOk());
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(renderDao).releaseParts("user", "laptop");
		verify(characterDao).release("user", "laptop");
		verify(dao).closeRun("cloud", "done", "Tesla T4");
		verify(dao).saveState("cloud", "ready", "");
	}

	@Test
	void stopWithNothingRunningChangesNothing() {
		when(dao.find("user")).thenReturn(cloud("ready", "laptop", 0, -1, -1));
		assertEquals(RenderCloudServiceImple.NOTE_NOT_RUNNING, call("stop", Map.of()).getNote());
		verify(renderDao, never()).revokeLaptop(anyString(), anyString());
	}

	@Test
	void removeEndsTheSessionAndDeletesTheKeyAndItsLaptopRow() {
		when(dao.find("user")).thenReturn(cloud("working", "laptop", 0, 300, 10));
		assertTrue(call("remove", Map.of()).isOk());
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(renderDao).deleteLaptop("user", "laptop");
		verify(dao).delete("user");
	}

	@Test
	void settingsKeepTheHoursInsideTheLimit() {
		when(dao.saveSettings("user", 1, false)).thenReturn(true);
		assertTrue(call("settings", Map.of("hoursMax", 0, "video", false)).isOk());
		assertEquals(RenderCloudServiceImple.NOTE_NO_KEY, call("settings", Map.of("hoursMax", 12)).getNote());
	}

	@Test
	void theTimedCheckStartsKaggleOnlyWhenAPartHasWaited() {
		when(dao.findAll()).thenReturn(List.of(cloud("ready", null, 0, -1, -1)));
		service.tick();
		verify(dao, never()).openRun(anyString(), anyString());
		when(dao.waiting("user")).thenReturn(2);
		service.tick();
		verify(dao).openRun("cloud", "work");
	}

	@Test
	void theTimedCheckLeavesAUserAloneWhenVideoIsOffTheWeekIsUsedOrTheKeyHasAProblem() {
		when(dao.waiting("user")).thenReturn(2);
		Cloud off = new Cloud("cloud", "user", "meera-k", "locked", "wxyz", 25, false, "ready", "", null, "", 0, -1, -1);
		when(dao.findAll()).thenReturn(List.of(off, cloud("ready", null, 25 * 60, -1, -1), cloud("problem", null, 0, -1, -1)));
		service.tick();
		verify(dao, never()).openRun(anyString(), anyString());
	}

	@Test
	void aSessionThatCallsInIsShownAsWorking() {
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 240, 30)));
		service.tick();
		verify(dao).saveState("cloud", "working", "");
		verify(kaggle, never()).status(anyString(), anyString(), anyString());
	}

	@Test
	void aNewSessionIsGivenTimeToStart() {
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 600, -1)));
		service.tick();
		verify(dao, never()).closeRun(anyString(), anyString(), anyString());
		verify(kaggle, never()).status(anyString(), anyString(), anyString());
	}

	@Test
	void aSessionThatNeverCalledIsClosedWithKagglesReason() {
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 1300, -1)));
		when(kaggle.status("meera-k", KAGGLE_KEY, RenderCloudServiceImple.SLUG)).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "error", "No GPU left this week"));
		service.tick();
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(dao).closeRun("cloud", RenderCloudServiceImple.NOTE_NOT_STARTED + " No GPU left this week", "");
		verify(dao).saveState("cloud", "ready", RenderCloudServiceImple.NOTE_NOT_STARTED + " No GPU left this week");
	}

	@Test
	void aFinishedSessionIsClosedWithoutAComplaint() {
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 0, 3000, 200)));
		when(kaggle.status(anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "complete", ""));
		service.tick();
		verify(dao).closeRun("cloud", "done", "");
		verify(dao).saveState("cloud", "ready", "");
	}

	@Test
	void aQuietSessionKaggleStillRunsIsKeptUntilTheSilenceLimit() {
		when(kaggle.status(anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "running", ""));
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 0, 3000, 200)));
		service.tick();
		verify(dao, never()).closeRun(anyString(), anyString(), anyString());
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 0, 3000, 901)));
		service.tick();
		verify(dao).closeRun("cloud", RenderCloudServiceImple.NOTE_SILENT, "");
	}

	@Test
	void anOpenSessionIsEndedWhenTheWeekIsUsedUp() {
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 25 * 60, 3000, 20)));
		service.tick();
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(dao).saveState("cloud", "ready", RenderCloudServiceImple.NOTE_HOURS);
	}

	@Test
	void oneUsersFaultDoesNotStopTheCheckForTheNext() {
		Cloud other = new Cloud("cloud-2", "user-2", "ravi-s", "locked", "wxyz", 25, true, "ready", "", null, "", 0, -1, -1);
		when(dao.findAll()).thenReturn(List.of(cloud("ready", null, 0, -1, -1), other));
		when(dao.waiting("user")).thenThrow(new IllegalStateException("made-up fault"));
		when(dao.waiting("user-2")).thenReturn(1);
		service.tick();
		verify(dao).openRun("cloud-2", "work");
	}

	@Test
	void anAddressThatIsNotAPlainHttpsSiteFallsBackToTheLiveSite() {
		service = new RenderCloudServiceImple(dao, renderDao, characterDao, kaggle, cipher, context, "http://bad.example/\"; rm", Runnable::run);
		when(dao.find("user")).thenReturn(cloud("ready", null, 0, -1, -1));
		call("test", new LinkedHashMap<>());
		ArgumentCaptor<String> script = ArgumentCaptor.forClass(String.class);
		verify(kaggle).push(anyString(), anyString(), anyString(), anyString(), script.capture());
		assertTrue(script.getValue().contains("SITE = \"" + RenderCloudServiceImple.DEFAULT_SITE + "\""));
	}

	@Test
	void anUnknownCallIsRefused() {
		assertFalse(call("anything", Map.of()).isOk());
		verify(dao, never()).find(any());
	}

	@Test
	void aCheckStillRunningIsNotStartedTwiceAndTheNextOneRunsAfterIt() {
		java.util.List<Runnable> queued = new java.util.ArrayList<>();
		service = new RenderCloudServiceImple(dao, renderDao, characterDao, kaggle, cipher, context, "https://wealth.example", queued::add);
		when(dao.findAll()).thenReturn(List.of());
		service.tick();
		service.tick();
		assertEquals(1, queued.size());
		queued.remove(0).run();
		service.tick();
		assertEquals(1, queued.size());
		queued.remove(0).run();
		verify(dao, org.mockito.Mockito.times(2)).findAll();
	}

	@Test
	void aFaultWhileReadingTheKeysLeavesTheNextCheckFree() {
		when(dao.findAll()).thenThrow(new IllegalStateException("made-up fault")).thenReturn(List.of());
		service.tick();
		service.tick();
		verify(dao, org.mockito.Mockito.times(2)).findAll();
	}
}
