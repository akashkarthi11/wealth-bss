package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;

class CharacterServiceImpleTest {

	private static final String ID = "11111111-2222-3333-4444-555555555555";

	private final IfWealthCharacterDao dao = mock(IfWealthCharacterDao.class);
	private final CharacterServiceImple service = new CharacterServiceImple(dao, mock(IfRequestContextService.class));

	@BeforeEach
	void setUp() {
		when(dao.findJobs(any())).thenReturn(List.of(new IfWealthCharacterDao.Jobs("laptop", true, true)));
		when(dao.findCharacters(any())).thenReturn(List.of(new IfWealthCharacterDao.Character(ID, "Meera", "{\"kind\":\"Girl\",\"looks\":\"tall\"}")));
		when(dao.holds(ID, 1, "laptop")).thenReturn(true);
	}

	private AiCallRequestDto ask(String call, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall(call);
		request.setData(data);
		return request;
	}

	private String version(String state) {
		when(dao.findVersions(any())).thenReturn(List.of(new IfWealthCharacterDao.Version(ID, 1, state, "", "", "", "", "")));
		return state;
	}

	private Map<String, Object> piece(String kind, int offset, byte[] bytes) {
		return Map.of("id", ID, "version", 1, "kind", kind, "offset", offset, "bytes", Base64.getEncoder().encodeToString(bytes));
	}

	@Test
	void aNewCharacterNeedsTheRightAndTheNeededFields() {
		assertEquals(CharacterServiceImple.NOTE_RIGHT, service.owner(ask("create", Map.of("name", "Meera"))).getNote());
		assertEquals(CharacterServiceImple.NOTE_DETAILS, service.owner(ask("create", Map.of("name", "Meera", "confirmed", true, "details", Map.of("kind", "Girl")))).getNote());
		verify(dao, never()).insertCharacter(any(), anyString(), anyString(), any());
		when(dao.insertCharacter(any(), eq("Meera"), anyString(), any())).thenReturn(ID);
		assertEquals("ok", service.owner(ask("create", Map.of("name", "Meera", "confirmed", true, "details", Map.of("kind", "Girl", "age", "10", "odd", "x")))).getCode());
		verify(dao).insertVersion(ID, 1, "new", "");
	}

	@Test
	void anEditKeepsTheFormsAndIsRefusedWhileALaptopWorks() {
		when(dao.findCharacters(any())).thenReturn(List.of(new IfWealthCharacterDao.Character(ID, "Meera", "{\"kind\":\"Girl\",\"looks\":\"tall\",\"forms\":[{\"name\":\"Power\"}]}")));
		version("approved");
		var answer = service.owner(ask("edit", Map.of("id", ID, "name", " Meera  K ", "details", Map.of("kind", "Girl", "age", "12", "odd", "x", "forms", "y"))));
		assertEquals(CharacterServiceImple.NOTE_DETAILS, answer.getNote());
		Map<String, Object> words = new LinkedHashMap<>();
		words.put("kind", "Girl");
		words.put("age", "12");
		words.put("looks", "short");
		answer = service.owner(ask("edit", Map.of("id", ID, "name", " Meera  K ", "details", words)));
		assertEquals(CharacterServiceImple.NOTE_EDITED, answer.getNote());
		verify(dao).updateCharacter(any(), eq(ID), eq("Meera K"), eq("{\"kind\":\"Girl\",\"age\":\"12\",\"looks\":\"short\",\"forms\":[{\"name\":\"Power\"}]}"));
		version("designing");
		assertEquals(CharacterServiceImple.NOTE_WORKING, service.owner(ask("edit", Map.of("id", ID, "name", "Meera", "details", Map.of("kind", "Girl", "age", "12", "looks", "short")))).getNote());
		assertEquals("refused", service.owner(ask("edit", Map.of("id", "22222222-2222-3333-4444-555555555555", "name", "x", "details", Map.of()))).getCode());
	}

	@Test
	void anImageIsChangedOrRemovedOnlyWhenNoLaptopIsWorking() {
		String jpeg = Base64.getEncoder().encodeToString(new byte[] { (byte) 0xff, (byte) 0xd8, (byte) 0xff, 0, 0, 0, 0, 0, 0, 0 });
		version("approved");
		assertEquals("ok", service.owner(ask("ref", Map.of("id", ID, "n", 2, "bytes", jpeg))).getCode());
		verify(dao).saveFile(eq(ID), eq(0), eq("ref2"), eq("image/jpeg"), any());
		// a new image guides AI video until the owner unticks it
		verify(dao).saveForAi(any(), eq(ID), eq("ref2"), eq(true));
		assertEquals("refused", service.owner(ask("ref", Map.of("id", ID, "n", 4, "bytes", jpeg))).getCode());
		assertEquals("ok", service.owner(ask("unref", Map.of("id", ID, "n", 2))).getCode());
		verify(dao).deleteReference(any(), eq(ID), eq("ref2"));
		version("designing");
		assertEquals("refused", service.owner(ask("ref", Map.of("id", ID, "n", 1, "bytes", jpeg))).getCode());
		assertEquals(CharacterServiceImple.NOTE_WORKING, service.owner(ask("unref", Map.of("id", ID, "n", 1))).getNote());
		verify(dao, never()).deleteReference(any(), eq(ID), eq("ref1"));
	}

	@Test
	@SuppressWarnings("unchecked")
	void aReferenceImageIsLeftOutOfAiVideoInAnyState() {
		version("designing");
		when(dao.saveForAi(any(), eq(ID), eq("ref2"), eq(false))).thenReturn(true);
		when(dao.findAiOff(any())).thenReturn(List.of(ID + ":ref2", "22222222-2222-3333-4444-555555555555:ref1"));
		var answer = service.owner(ask("ref-ai", Map.of("id", ID, "n", 2, "on", false)));
		assertEquals(CharacterServiceImple.NOTE_JOBS, answer.getNote());
		assertEquals(List.of("ref2"), ((List<Map<String, Object>>) answer.getData().get("characters")).get(0).get("refsNoAi"));
		// no such image, and no such place
		assertEquals(CharacterServiceImple.NOTE_NOT_NOW, service.owner(ask("ref-ai", Map.of("id", ID, "n", 3, "on", true))).getNote());
		assertEquals(CharacterServiceImple.NOTE_NOT_NOW, service.owner(ask("ref-ai", Map.of("id", ID, "n", 4, "on", true))).getNote());
		verify(dao, never()).saveForAi(any(), anyString(), eq("ref4"), eq(true));
	}

	@Test
	void theLastImageStaysWhenNoWordsSayHowItLooks() {
		when(dao.findCharacters(any())).thenReturn(List.of(new IfWealthCharacterDao.Character(ID, "Meera", "{\"kind\":\"Girl\"}")));
		when(dao.findFiles(any())).thenReturn(List.of(new IfWealthCharacterDao.FileInfo(ID, 0, "ref1", "image/jpeg", 10)));
		version("pending");
		assertEquals(CharacterServiceImple.NOTE_DETAILS, service.owner(ask("unref", Map.of("id", ID, "n", 1))).getNote());
		verify(dao, never()).deleteReference(any(), anyString(), anyString());
		when(dao.findFiles(any())).thenReturn(List.of(new IfWealthCharacterDao.FileInfo(ID, 0, "ref1", "image/jpeg", 10), new IfWealthCharacterDao.FileInfo(ID, 0, "ref2", "image/jpeg", 10)));
		assertEquals("ok", service.owner(ask("unref", Map.of("id", ID, "n", 1))).getCode());
	}

	@Test
	void changesMakeANewVersionAndAnApprovedOneStays() {
		version("check");
		service.owner(ask("changes", Map.of("id", ID, "text", "longer hair")));
		verify(dao).move(any(), eq(ID), eq(1), eq("check"), eq("replaced"));
		verify(dao).insertVersion(ID, 2, "pending", "longer hair");
		version("pending");
		assertEquals(CharacterServiceImple.NOTE_NOT_NOW, service.owner(ask("changes", Map.of("id", ID, "text", "x"))).getNote());
	}

	@Test
	void onlyPicturesAndAModelAreTakenFromALaptop() {
		byte[] jpeg = { (byte) 0xff, (byte) 0xd8, (byte) 0xff, 0, 0, 0, 0, 0, 0, 0 };
		byte[] glb = "glTF123456789".getBytes();
		assertEquals("ok", service.laptop("user", "laptop", "design-chunk", piece("front", 0, jpeg)).getCode());
		assertEquals("ok", service.laptop("user", "laptop", "design-chunk", piece("model", 0, glb)).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-chunk", piece("front", 0, "<script>alert(1)</script>".getBytes())).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-chunk", piece("model", 0, jpeg)).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-chunk", piece("scene.js", 0, glb)).getCode());
		verify(dao, never()).saveFile(anyString(), anyInt(), eq("scene.js"), anyString(), any());
	}

	@Test
	void aFormAddedToABuiltCharacterAsksForANewVersion() {
		version("check");
		var answer = service.owner(ask("add-form", Map.of("id", ID, "name", "Power", "when", "fights", "look", "blue glow")));
		assertEquals(CharacterServiceImple.NOTE_FORM_ADDED, answer.getNote());
		verify(dao).updateDetails(any(), eq(ID), eq("{\"kind\":\"Girl\",\"looks\":\"tall\",\"forms\":[{\"name\":\"Power\",\"when\":\"fights\",\"look\":\"blue glow\"}]}"));
		verify(dao).insertVersion(ID, 2, "pending", "Add the \"Power\" form. Keep the other forms as they are.");
		assertEquals(CharacterServiceImple.NOTE_FORM, service.owner(ask("add-form", Map.of("id", ID, "name", "normal", "look", "x"))).getNote());
		version("designing");
		assertEquals(CharacterServiceImple.NOTE_NOT_NOW, service.owner(ask("add-form", Map.of("id", ID, "name", "Power", "look", "x"))).getNote());
	}

	@Test
	void everyFormNeedsItsFrontPicture() {
		when(dao.findCharacters(any())).thenReturn(List.of(new IfWealthCharacterDao.Character(ID, "Meera", "{\"forms\":[{\"name\":\"Power\"}]}")));
		when(dao.fileSize(ID, 1, "front")).thenReturn(10L);
		when(dao.fileSize(ID, 1, "model")).thenReturn(10L);
		assertEquals("refused", service.laptop("user", "laptop", "design-done", Map.of("id", ID, "version", 1)).getCode());
		when(dao.fileSize(ID, 1, "f2-front")).thenReturn(10L);
		assertEquals("ok", service.laptop("user", "laptop", "design-done", Map.of("id", ID, "version", 1)).getCode());
		byte[] jpeg = { (byte) 0xff, (byte) 0xd8, (byte) 0xff, 0, 0, 0, 0, 0, 0, 0 };
		assertEquals("ok", service.laptop("user", "laptop", "design-chunk", piece("f2-front", 0, jpeg)).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-chunk", piece("f4-front", 0, jpeg)).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-chunk", piece("f2-model", 0, jpeg)).getCode());
	}

	@Test
	void aTickedChannelIsSavedAndListed() {
		version("approved");
		when(dao.findChannels(any())).thenReturn(List.of(new IfWealthCharacterDao.Link(ID, "channel-a")));
		var answer = service.owner(ask("channel", Map.of("id", ID, "channelId", ID, "on", true)));
		verify(dao).setChannel(any(), eq(ID), eq(ID), eq(true));
		var first = (Map<?, ?>) ((List<?>) answer.getData().get("characters")).get(0);
		assertEquals(List.of("channel-a"), first.get("channels"));
	}

	@Test
	void aClipMustBeAnMp4AndAPictureMustNot() {
		byte[] mp4 = "\0\0\0 ftypisom0000".getBytes();
		assertEquals("ok", service.laptop("user", "laptop", "design-chunk", piece("clip", 0, mp4)).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-chunk", piece("front", 0, mp4)).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-chunk", piece("clip", 0, "glTF123456789".getBytes())).getCode());
		when(dao.readFile(any(), eq(ID), eq(1), eq("clip"), eq(0L), anyInt())).thenReturn(new IfWealthCharacterDao.Piece("video/mp4", mp4.length, mp4));
		assertEquals(mp4.length, service.owner(ask("clip", Map.of("id", ID, "version", 1, "offset", 0))).getData().get("size"));
		assertEquals("refused", service.owner(ask("clip", Map.of("id", ID, "version", 1, "offset", 999))).getCode());
	}

	@Test
	void theLaptopLearnsWhichChannelsUseAnApprovedCharacter() {
		version("approved");
		when(dao.findChannels(any())).thenReturn(List.of(new IfWealthCharacterDao.Link(ID, "channel-a")));
		var one = (Map<?, ?>) ((List<?>) service.laptop("user", "other", "character-list", Map.of()).getData().get("characters")).get(0);
		assertEquals(List.of("channel-a"), one.get("channels"));
		version("check");
		assertEquals(List.of(), service.laptop("user", "other", "character-list", Map.of()).getData().get("characters"));
	}

	@Test
	void aLaptopNotTickedToDesignGetsNothing() {
		assertEquals("refused", service.laptop("user", "other", "design-next", Map.of()).getCode());
		verify(dao, never()).claim(anyString(), anyString());
		assertEquals("refused", service.laptop("user", "laptop", "design-done", Map.of("id", ID, "version", 1)).getCode());
	}

	@Test
	void onlyABinaryFbxFileIsKeptAndItArrivesInPieces() {
		byte[] fbx = "Kaydara FBX Binary  rest".getBytes();
		assertEquals("ok", service.owner(ask("motion", Map.of("name", "Walking", "size", 30, "offset", 0, "bytes", Base64.getEncoder().encodeToString(fbx)))).getCode());
		verify(dao).saveMotion(any(), eq("Walking"), eq(30), any());
		assertEquals("refused", service.owner(ask("motion", Map.of("name", "Walking", "size", 30, "offset", 24, "bytes", "AAAA"))).getCode());
		assertEquals("refused", service.owner(ask("motion", Map.of("name", "../x", "size", 30, "offset", 0, "bytes", Base64.getEncoder().encodeToString(fbx)))).getCode());
		assertEquals("refused", service.owner(ask("motion", Map.of("name", "Idle", "size", 30, "offset", 0, "bytes", Base64.getEncoder().encodeToString("<script></script>not fbx".getBytes())))).getCode());
		assertEquals("refused", service.owner(ask("motion", Map.of("name", "Idle", "size", CharacterServiceImple.MOTION_MAX + 1, "offset", 0, "bytes", Base64.getEncoder().encodeToString(fbx)))).getCode());
		verify(dao, never()).saveMotion(any(), eq("Idle"), anyInt(), any());
	}

	@Test
	void onlyADesignerLaptopFetchesTheMovements() {
		when(dao.findMotions(any())).thenReturn(List.of(new IfWealthCharacterDao.Motion(ID, "Walking", 30)));
		assertEquals(1, ((List<?>) service.laptop("user", "laptop", "design-motions", Map.of()).getData().get("motions")).size());
		assertEquals("refused", service.laptop("user", "other", "design-motions", Map.of()).getCode());
	}

	@Test
	void onlyAGlbOrBinaryFbxModelIsTakenForAFormThatExists() {
		String glb = Base64.getEncoder().encodeToString("glTF123456789".getBytes());
		assertEquals("ok", service.owner(ask("model", Map.of("id", ID, "form", 1, "name", "shiva.glb", "size", 13, "offset", 0, "bytes", glb))).getCode());
		verify(dao).startModel(eq(ID), eq(1), eq("shiva.glb"), eq(13), eq("other"), eq(""), any());
		assertEquals("refused", service.owner(ask("model", Map.of("id", ID, "form", 2, "name", "shiva.glb", "size", 13, "offset", 0, "bytes", glb))).getCode());
		assertEquals("refused", service.owner(ask("model", Map.of("id", ID, "form", 1, "name", "shiva.fbx", "size", 13, "offset", 0, "bytes", glb))).getCode());
		assertEquals("refused", service.owner(ask("model", Map.of("id", ID, "form", 1, "name", "shiva.exe", "size", 13, "offset", 0, "bytes", glb))).getCode());
		assertEquals("refused", service.owner(ask("model", Map.of("id", ID, "form", 1, "name", "shiva.glb", "size", CharacterServiceImple.OWN_MODEL_MAX + 1, "offset", 0, "bytes", glb))).getCode());
	}

	@Test
	void onlyTheHoldingLaptopFetchesTheOwnersModel() {
		when(dao.findModels(any())).thenReturn(List.of(new IfWealthCharacterDao.Model(ID, 1, "shiva.glb", 13, "meshy", CharacterServiceImple.MESHY_CREDIT, "")));
		when(dao.modelPart(ID, 1, 0)).thenReturn("glTF123456789".getBytes());
		assertEquals("ok", service.laptop("user", "laptop", "design-model", Map.of("id", ID, "version", 1, "form", 1, "offset", 0)).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-model", Map.of("id", ID, "version", 2, "form", 1, "offset", 0)).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-model", Map.of("id", ID, "version", 1, "form", 2, "offset", 0)).getCode());
	}

	@Test
	void agnesGetsTheFirstPictureOfAWaitingTrialOnlyWhenAKeyIsSaved() {
		AgnesTrialRunner agnes = mock(AgnesTrialRunner.class);
		CharacterServiceImple withAgnes = new CharacterServiceImple(dao, mock(IfRequestContextService.class), agnes);
		assertEquals(CharacterServiceImple.NOTE_AGNES_NO_KEY, service.owner(ask("trial-agnes", Map.of("id", ID))).getNote());
		assertEquals(CharacterServiceImple.NOTE_AGNES_NO_KEY, withAgnes.owner(ask("trial-agnes", Map.of("id", ID))).getNote());
		when(agnes.ready()).thenReturn(true);
		assertEquals(CharacterServiceImple.NOTE_TRIAL_REFS, withAgnes.owner(ask("trial-agnes", Map.of("id", ID))).getNote());
		when(dao.findFiles(any())).thenReturn(List.of(new IfWealthCharacterDao.FileInfo(ID, 0, "ref1", "image/jpeg", 3)));
		byte[] picture = { 1, 2, 3 };
		when(dao.readFile(any(), eq(ID), eq(0), eq("ref1"), eq(0L), anyInt())).thenReturn(new IfWealthCharacterDao.Piece("image/jpeg", 3, picture));
		assertEquals(CharacterServiceImple.NOTE_AGNES_NONE, withAgnes.owner(ask("trial-agnes", Map.of("id", ID))).getNote());
		verify(agnes, never()).start(anyString(), anyString(), any());
		when(dao.claimServiceTrial(any(), eq(ID), anyString())).thenReturn(true);
		assertEquals(CharacterServiceImple.NOTE_AGNES_STARTED, withAgnes.owner(ask("trial-agnes", Map.of("id", ID))).getNote());
		verify(agnes).start(ID, "image/jpeg", picture);
	}

	@Test
	void theAgnesBoxSaysWhetherAKeyIsSavedAndChecksItOnlyWhenAsked() {
		AgnesTrialRunner agnes = mock(AgnesTrialRunner.class);
		CharacterServiceImple withAgnes = new CharacterServiceImple(dao, mock(IfRequestContextService.class), agnes);
		assertEquals(false, service.owner(ask("agnes", Map.of())).getData().get("ready"));
		when(agnes.ready()).thenReturn(true);
		when(agnes.model()).thenReturn("agnes-video-2.5-flash");
		assertEquals(true, withAgnes.owner(ask("agnes", Map.of())).getData().get("ready"));
		verify(agnes, never()).check();
		when(agnes.check()).thenReturn("");
		assertEquals(CharacterServiceImple.NOTE_AGNES_KEY_GOOD, withAgnes.owner(ask("agnes", Map.of("check", true))).getNote());
		when(agnes.check()).thenReturn("401 Unauthorized");
		assertEquals(CharacterServiceImple.NOTE_AGNES_KEY_BAD + "401 Unauthorized", withAgnes.owner(ask("agnes", Map.of("check", true))).getNote());
	}

	@Test
	void anAiTrialNeedsAReferenceImageTickedForAiVideo() {
		assertEquals(CharacterServiceImple.NOTE_TRIAL_REFS, service.owner(ask("trial", Map.of("id", ID))).getNote());
		when(dao.findFiles(any())).thenReturn(List.of(new IfWealthCharacterDao.FileInfo(ID, 0, "ref1", "image/jpeg", 10), new IfWealthCharacterDao.FileInfo(ID, 1, "front", "image/png", 10)));
		when(dao.findAiOff(any())).thenReturn(List.of(ID + ":ref1"));
		assertEquals(CharacterServiceImple.NOTE_TRIAL_REFS, service.owner(ask("trial", Map.of("id", ID))).getNote());
		verify(dao, never()).startTrial(any(), anyString());
		when(dao.findAiOff(any())).thenReturn(List.of());
		assertEquals(CharacterServiceImple.NOTE_TRIAL_MAKING, service.owner(ask("trial", Map.of("id", ID))).getNote());
		when(dao.startTrial(any(), eq(ID))).thenReturn(true);
		assertEquals(CharacterServiceImple.NOTE_TRIAL_SENT, service.owner(ask("trial", Map.of("id", ID))).getNote());
		assertEquals(CharacterServiceImple.NOTE_NOT_NOW, service.owner(ask("trial", Map.of("id", "22222222-2222-3333-4444-555555555555"))).getNote());
	}

	@Test
	@SuppressWarnings("unchecked")
	void theSheetShowsTheTrialWithItsClipsAndWhatWasMeasured() {
		when(dao.findTrials(any())).thenReturn(List.of(new IfWealthCharacterDao.Trial(ID, "done", "", "All three made.", "{\"model\":\"Free model\",\"clips\":[{\"n\":1,\"minutes\":14}]}", "Designer", "2027-01-02T10:15", List.of(1, 2, 3))));
		var characters = (List<Map<String, Object>>) service.owner(ask("list", Map.of())).getData().get("characters");
		Map<String, Object> trial = (Map<String, Object>) characters.get(0).get("trial");
		assertEquals("done", trial.get("state"));
		assertEquals(List.of(1, 2, 3), trial.get("clips"));
		assertEquals("Free model", ((Map<String, Object>) trial.get("result")).get("model"));
		when(dao.findTrials(any())).thenReturn(List.of());
		characters = (List<Map<String, Object>>) service.owner(ask("list", Map.of())).getData().get("characters");
		assertEquals(null, characters.get(0).get("trial"));
	}

	@Test
	void aTrialClipIsReadInPiecesAndATrialIsTakenBack() {
		when(dao.readTrialClip(any(), eq(ID), eq(2), eq(0L), anyInt())).thenReturn(new IfWealthCharacterDao.Piece("video/mp4", 5, new byte[] { 1, 2, 3, 4, 5 }));
		var answer = service.owner(ask("trial-clip", Map.of("id", ID, "n", 2, "offset", 0)));
		assertEquals("ok", answer.getCode());
		assertEquals(5, answer.getData().get("size"));
		assertEquals("refused", service.owner(ask("trial-clip", Map.of("id", ID, "n", 3, "offset", 0))).getCode());
		assertEquals("refused", service.owner(ask("trial-clip", Map.of("id", ID, "n", 2))).getCode());
		assertEquals(CharacterServiceImple.NOTE_NOT_NOW, service.owner(ask("untrial", Map.of("id", ID))).getNote());
		when(dao.dropTrial(any(), eq(ID))).thenReturn(true);
		assertEquals(CharacterServiceImple.NOTE_TRIAL_REMOVED, service.owner(ask("untrial", Map.of("id", ID))).getNote());
	}

	@Test
	@SuppressWarnings("unchecked")
	void aDesignerLaptopTakesATrialWithOnlyTheImagesTickedForAiVideo() {
		assertEquals(CharacterServiceImple.NOTE_NO_TRIAL, service.laptop("user", "laptop", "design-trial-next", Map.of()).getNote());
		assertEquals(CharacterServiceImple.NOTE_NOT_DESIGNER, service.laptop("user", "other", "design-trial-next", Map.of()).getNote());
		when(dao.claimTrial("user", "laptop")).thenReturn(ID);
		when(dao.findFiles(any())).thenReturn(List.of(new IfWealthCharacterDao.FileInfo(ID, 0, "ref1", "image/jpeg", 10), new IfWealthCharacterDao.FileInfo(ID, 0, "ref2", "image/png", 20),
				new IfWealthCharacterDao.FileInfo(ID, 1, "front", "image/png", 10)));
		when(dao.findAiOff(any())).thenReturn(List.of(ID + ":ref2"));
		var answer = service.laptop("user", "laptop", "design-trial-next", Map.of());
		assertEquals("Meera", answer.getData().get("name"));
		var files = (List<Map<String, Object>>) answer.getData().get("files");
		assertEquals(1, files.size());
		assertEquals("ref1", files.get(0).get("kind"));
	}

	@Test
	void onlyTheHoldingLaptopSendsTrialClipsAndOnlyMp4IsTaken() {
		byte[] mp4 = new byte[] { 0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 2, 0 };
		Map<String, Object> first = Map.of("id", ID, "n", 1, "offset", 0, "bytes", Base64.getEncoder().encodeToString(mp4));
		assertEquals(CharacterServiceImple.NOTE_NOT_YOUR_TRIAL, service.laptop("user", "laptop", "design-trial-chunk", first).getNote());
		when(dao.holdsTrial(ID, "laptop")).thenReturn(true);
		assertEquals("ok", service.laptop("user", "laptop", "design-trial-chunk", first).getCode());
		verify(dao).saveTrialClip(eq(ID), eq(1), any());
		assertEquals("refused", service.laptop("user", "laptop", "design-trial-chunk", Map.of("id", ID, "n", 4, "offset", 0, "bytes", Base64.getEncoder().encodeToString(mp4))).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-trial-chunk", Map.of("id", ID, "n", 2, "offset", 0, "bytes", Base64.getEncoder().encodeToString("<html>not a clip</html>".getBytes()))).getCode());
		verify(dao, never()).saveTrialClip(eq(ID), eq(2), any());
		// a later piece is added only at the clip's present end; a repeat of the last piece is fine
		Map<String, Object> later = Map.of("id", ID, "n", 1, "offset", 16, "bytes", "AAAA");
		assertEquals("refused", service.laptop("user", "laptop", "design-trial-chunk", later).getCode());
		when(dao.trialClipSize(ID, 1)).thenReturn(19L);
		assertEquals("ok", service.laptop("user", "laptop", "design-trial-chunk", later).getCode());
		when(dao.appendTrialClip(eq(ID), eq(1), eq(16L), any())).thenReturn(true);
		assertEquals("ok", service.laptop("user", "laptop", "design-trial-chunk", later).getCode());
		assertEquals("refused", service.laptop("user", "laptop", "design-trial-chunk", Map.of("id", ID, "n", 1, "offset", CharacterServiceImple.TRIAL_CLIP_MAX, "bytes", "AAAA")).getCode());
		service.laptop("user", "laptop", "design-trial-progress", Map.of("id", ID, "text", "x".repeat(300)));
		verify(dao).trialProgress(ID, "laptop", "x".repeat(200));
	}

	@Test
	void aFinishedTrialKeepsOnlyTheNamedMeasuresAndFailsWithoutAClip() {
		when(dao.holdsTrial(ID, "laptop")).thenReturn(true);
		Map<String, Object> clip = new LinkedHashMap<>();
		clip.put("n", 1);
		clip.put("minutes", 14.5);
		clip.put("shot", "Walks to the camera");
		clip.put("odd", "<script>");
		clip.put("seconds", -3);
		Map<String, Object> sent = new LinkedHashMap<>();
		sent.put("model", "Free model");
		sent.put("odd", Map.of("deep", "x"));
		sent.put("diskGb", 21);
		sent.put("clips", List.of(clip, "junk", clip, clip, clip));
		service.laptop("user", "laptop", "design-trial-done", Map.of("id", ID, "note", "No clip: the card ran out of memory.", "result", sent));
		verify(dao).finishTrial(ID, "laptop", "failed", "No clip: the card ran out of memory.",
				"{\"model\":\"Free model\",\"diskGb\":21,\"clips\":[{\"n\":1,\"minutes\":14.5,\"shot\":\"Walks to the camera\"},{\"n\":1,\"minutes\":14.5,\"shot\":\"Walks to the camera\"},{\"n\":1,\"minutes\":14.5,\"shot\":\"Walks to the camera\"}]}");
		when(dao.trialClipSize(ID, 2)).thenReturn(100L);
		service.laptop("user", "laptop", "design-trial-done", Map.of("id", ID, "note", "Two of three."));
		verify(dao).finishTrial(ID, "laptop", "done", "Two of three.", "{}");
		assertEquals("refused", service.laptop("user", "other", "design-trial-done", Map.of("id", ID)).getCode());
	}
}
