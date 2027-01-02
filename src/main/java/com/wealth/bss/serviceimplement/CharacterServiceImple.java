package com.wealth.bss.serviceimplement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfCharacterService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

@Service
public class CharacterServiceImple implements IfCharacterService {

	static final int CHARACTERS_MAX = 50;
	static final int VERSIONS_MAX = 50;
	static final int CHUNK_MAX = 2 * 1024 * 1024;
	static final long PICTURE_MAX = 2L * 1024 * 1024;
	static final long MODEL_MAX = 16L * 1024 * 1024;
	static final long CLIP_MAX = 32L * 1024 * 1024;
	static final long TRIAL_CLIP_MAX = 16L * 1024 * 1024;
	static final int TRIAL_CLIPS = 3;
	// What a laptop may report about a trial: short texts and plain numbers, by name. Anything else it sends is dropped.
	static final List<String> TRIAL_TEXTS = List.of("model", "software", "card", "memory", "ram", "size", "fewerPictures");
	static final List<String> TRIAL_NUMBERS = List.of("installMinutes", "diskGb");
	static final List<String> CLIP_NUMBERS = List.of("n", "seconds", "pictures", "picturesASecond", "minutes", "peakMemoryGb");
	static final int MOTIONS_MAX = 40;
	static final int MOTION_MAX = 5 * 1024 * 1024;
	private static final Pattern MOTION_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9 _()+.,'-]{0,59}$");
	private static final byte[] FBX = "Kaydara FBX Binary  ".getBytes(StandardCharsets.US_ASCII);
	static final String NOTE_MOTION = "Only binary .fbx files of at most 5 MB, with a plain name.";
	static final String NOTE_MOTIONS_FULL = "You can keep at most 40 movement files. Remove one first.";
	static final String NOTE_MOTION_REMOVED = "The movement is removed.";
	// An owner's model arrives and leaves in parts of this size.
	static final int MODEL_PART = 1024 * 1024;
	static final int OWN_MODEL_MAX = 30 * MODEL_PART;
	static final String MESHY_CREDIT = "3D model made with Meshy (CC BY 4.0)";
	static final String NOTE_MODEL = "Only one .glb or binary .fbx file of at most 30 MB, with a plain name.";
	static final String NOTE_MODEL_SAVED = "Saved.";
	static final String NOTE_MODEL_REMOVED = "The model is removed.";
	static final List<String> REFERENCES = List.of("ref1", "ref2", "ref3");
	static final List<String> RESULTS = List.of("front", "side", "face", "expressions", "model", "clip");
	// The normal form, and at most two more such as "Power"; their files are kept as f2-front, f3-model and so on.
	static final int FORMS_MAX = 2;
	private static final Pattern FORM_FILE = Pattern.compile("^(?:f([23])-)?([a-z]+)$");
	static final Set<String> FIELDS = Set.of("kind", "age", "looks", "clothes", "colours", "carries", "role", "power", "famousFor", "personality", "line", "family", "speaks", "voice", "style", "never");
	private static final Pattern ID = Pattern.compile("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");

	static final String NOTE_DETAILS = "Give a name, the kind, the age it looks and how it looks or a reference image.";
	static final String NOTE_RIGHT = "Tick that this is your own character or that you have the right to use the images.";
	static final String NOTE_TOO_MANY = "You can keep at most 50 characters. Delete one first.";
	static final String NOTE_FILE = "The file was not accepted: wrong type, size or place.";
	static final String NOTE_NOT_NOW = "That cannot be done in the character's present state.";
	static final String NOTE_CHANGES = "Say what should change.";
	static final String NOTE_SENT = "Sent. A designer laptop will pick it up.";
	static final String NOTE_AGAIN = "Sent back for a new version.";
	static final String NOTE_APPROVED = "Approved. Videos can use it now.";
	static final String NOTE_DELETED = "The character is deleted.";
	static final String NOTE_TAKEN_BACK = "Back to waiting.";
	static final String NOTE_JOBS = "Saved.";
	static final String NOTE_NOT_DESIGNER = "This laptop is not ticked to design characters.";
	static final String NOTE_NOTHING = "No character is waiting.";
	static final String NOTE_NOT_YOURS = "This laptop does not hold that design.";
	static final String NOTE_INCOMPLETE = "Send at least the front picture and model.glb, and a front picture of every form.";
	static final String NOTE_FORM = "Give the form a new name of 1 to 20 letters and say what is different. A character has at most 3 forms.";
	static final String NOTE_FORM_ADDED = "The form is added. A designer laptop will pick it up.";
	static final String NOTE_FORM_KEPT = "The form is added.";
	static final String NOTE_FORM_REMOVED = "The form is removed.";
	static final String NOTE_EDITED = "Saved.";
	static final String NOTE_TRIAL_SENT = "Sent. A designer laptop makes the three clips when it is told to follow the AI trial guide.";
	static final String NOTE_TRIAL_REFS = "Add a reference image and tick it for AI video first.";
	static final String NOTE_TRIAL_MAKING = "A laptop is making the trial now. Take it back first, or wait until it is finished.";
	static final String NOTE_AGNES_STARTED = "Agnes AI is making one clip from the first picture ticked for AI video. It shows here when it is ready, usually in some minutes.";
	static final String NOTE_AGNES_NO_KEY = "No Agnes AI key is saved on the server.";
	static final String NOTE_AGNES_KEY_GOOD = "Agnes AI accepts the key.";
	static final String NOTE_AGNES_KEY_BAD = "Agnes AI did not accept the key. It said: ";
	static final String NOTE_AGNES_NONE = "No AI trial is waiting for this character. Ask for the trial first.";
	static final String NOTE_TRIAL_REMOVED = "The trial is removed.";
	static final String NOTE_NO_TRIAL = "No AI trial is waiting.";
	static final String NOTE_NOT_YOUR_TRIAL = "This laptop does not hold that trial.";
	static final String NOTE_WORKING = "A laptop is working on this character. Take it back first, or wait until it is finished.";

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {
	};

	private final IfWealthCharacterDao dao;
	private final IfRequestContextService requestContextService;

	private final AgnesTrialRunner agnes;

	public CharacterServiceImple(IfWealthCharacterDao dao, IfRequestContextService requestContextService) {
		this(dao, requestContextService, null);
	}

	@org.springframework.beans.factory.annotation.Autowired
	public CharacterServiceImple(IfWealthCharacterDao dao, IfRequestContextService requestContextService, AgnesTrialRunner agnes) {
		this.dao = dao;
		this.requestContextService = requestContextService;
		this.agnes = agnes;
	}

	@Override
	public AiCallResultDto owner(AiCallRequestDto request) {
		requestContextService.requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		if (request == null || request.getCall() == null) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		String userId = RequestHeaderUtil.getUserId();
		String call = request.getCall();
		Map<String, Object> data = request.getData();
		switch (call) {
		case "list":
			return list(userId, "");
		case "create":
			return create(userId, data);
		case "ref":
			return reference(userId, data);
		case "unref":
			return unreference(userId, data);
		case "ref-ai":
			return referenceAi(userId, data);
		case "edit":
			return edit(userId, data);
		case "jobs":
			boolean saved = dao.setJobs(userId, id(data, "laptopId"), Boolean.TRUE.equals(data.get("render")), Boolean.TRUE.equals(data.get("design")));
			return result(call, saved ? "ok" : "refused", saved ? NOTE_JOBS : NOTE_NOT_NOW, new LinkedHashMap<>());
		case "channel":
			dao.setChannel(userId, id(data, "id"), id(data, "channelId"), Boolean.TRUE.equals(data.get("on")));
			return list(userId, NOTE_JOBS);
		case "motion":
			return motion(userId, data);
		case "unmotion":
			return list(userId, dao.deleteMotion(userId, id(data, "id")) ? NOTE_MOTION_REMOVED : NOTE_NOT_NOW);
		case "model":
			return model(userId, data);
		case "unmodel":
			return list(userId, owns(userId, id(data, "id")) && dao.deleteModel(id(data, "id"), number(data, "form")) ? NOTE_MODEL_REMOVED : NOTE_NOT_NOW);
		case "model-made":
			return modelMade(userId, data);
		case "file":
			return picture(userId, data);
		case "clip":
			return clip(userId, data);
		case "trial":
			return trial(userId, data);
		case "trial-agnes":
			return trialAgnes(userId, data);
		case "agnes":
			return agnesState(call, Boolean.TRUE.equals(data == null ? null : data.get("check")));
		case "untrial":
			return list(userId, dao.dropTrial(userId, id(data, "id")) ? NOTE_TRIAL_REMOVED : NOTE_NOT_NOW);
		case "trial-clip":
			return trialClip(userId, data);
		default:
			return decide(userId, call, data);
		}
	}

	private AiCallResultDto list(String userId, String note) {
		List<IfWealthCharacterDao.Version> versions = dao.findVersions(userId);
		List<IfWealthCharacterDao.FileInfo> files = dao.findFiles(userId);
		List<IfWealthCharacterDao.Link> links = dao.findChannels(userId);
		List<IfWealthCharacterDao.Model> models = dao.findModels(userId);
		List<String> aiOff = dao.findAiOff(userId);
		List<IfWealthCharacterDao.Trial> trials = dao.findTrials(userId);
		List<Map<String, Object>> characters = dao.findCharacters(userId).stream().map(one -> {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", one.id());
			map.put("name", one.name());
			map.put("details", read(one.details()));
			map.put("refs", files.stream().filter(f -> one.id().equals(f.characterId()) && f.version() == 0).map(IfWealthCharacterDao.FileInfo::kind).toList());
			// Reference images the owner left out of AI video.
			map.put("refsNoAi", aiOff.stream().filter(s -> s.startsWith(one.id() + ":")).map(s -> s.substring(one.id().length() + 1)).toList());
			map.put("channels", links.stream().filter(l -> one.id().equals(l.characterId())).map(IfWealthCharacterDao.Link::channelId).toList());
			map.put("models", models(models, one.id()));
			// The AI video trial, or null when none was asked for.
			map.put("trial", trials.stream().filter(t -> one.id().equals(t.characterId())).findFirst().map(t -> {
				Map<String, Object> trial = new LinkedHashMap<>();
				trial.put("state", t.state());
				trial.put("progress", t.progress());
				trial.put("note", t.note());
				trial.put("laptop", t.laptop());
				trial.put("at", t.at());
				trial.put("clips", t.clips());
				trial.put("result", read(t.result()));
				return trial;
			}).orElse(null));
			map.put("versions", versions.stream().filter(v -> one.id().equals(v.characterId())).map(v -> {
				Map<String, Object> version = new LinkedHashMap<>();
				version.put("version", v.version());
				version.put("state", v.state());
				version.put("changes", v.changes());
				version.put("note", v.note());
				version.put("progress", v.progress());
				version.put("laptop", v.laptop());
				version.put("at", v.at());
				version.put("files", files.stream().filter(f -> one.id().equals(f.characterId()) && f.version() == v.version()).map(IfWealthCharacterDao.FileInfo::kind).toList());
				return version;
			}).toList());
			return map;
		}).toList();
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("characters", characters);
		data.put("motions", motions(userId));
		data.put("laptops", dao.findJobs(userId).stream().map(j -> Map.<String, Object>of("id", j.laptopId(), "render", j.render(), "design", j.design())).toList());
		return result("list", "ok", note, data);
	}

	private List<Map<String, Object>> motions(String userId) {
		return dao.findMotions(userId).stream().map(m -> Map.<String, Object>of("id", m.id(), "name", m.name(), "size", m.size())).toList();
	}

	private static List<Map<String, Object>> models(List<IfWealthCharacterDao.Model> all, String characterId) {
		return all.stream().filter(m -> characterId.equals(m.characterId()))
				.map(m -> Map.<String, Object>of("form", m.form(), "name", m.name(), "size", m.size(), "madeWith", m.madeWith(), "credit", m.credit(), "at", m.at())).toList();
	}

	private boolean owns(String userId, String characterId) {
		return dao.findCharacters(userId).stream().anyMatch(c -> c.id().equals(characterId));
	}

	// The first part says what the file is; only a glTF or binary FBX model is taken.
	private AiCallResultDto model(String userId, Map<String, Object> data) {
		String id = id(data, "id");
		int form = number(data, "form");
		String name = text(data, "name").trim();
		int size = number(data, "size");
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		byte[] bytes = bytes(data);
		IfWealthCharacterDao.Character character = dao.findCharacters(userId).stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
		int forms = character != null && read(character.details()).get("forms") instanceof List<?> list ? list.size() : 0;
		boolean fbx = name.toLowerCase().endsWith(".fbx");
		if (character == null || form < 1 || form > 1 + forms || !MOTION_NAME.matcher(name).matches() || (!fbx && !name.toLowerCase().endsWith(".glb")) || bytes == null
				|| size < 1 || size > OWN_MODEL_MAX || offset < 0 || offset >= size || offset % MODEL_PART != 0 || bytes.length != Math.min(MODEL_PART, size - offset)) {
			return result("model", "refused", NOTE_MODEL, new LinkedHashMap<>());
		}
		if (offset == 0) {
			boolean right = fbx ? bytes.length >= FBX.length && Arrays.equals(bytes, 0, FBX.length, FBX, 0, FBX.length) : "model/gltf-binary".equals(mime(bytes));
			if (!right) {
				return result("model", "refused", NOTE_MODEL, new LinkedHashMap<>());
			}
			dao.startModel(id, form, name, size, "other", "", bytes);
		} else if (!dao.addModelPart(id, form, (int) (offset / MODEL_PART), size, offset, bytes)) {
			return result("model", "refused", NOTE_MODEL, new LinkedHashMap<>());
		}
		return result("model", "ok", "", map("have", offset + bytes.length));
	}

	private AiCallResultDto modelMade(String userId, Map<String, Object> data) {
		String id = id(data, "id");
		String made = text(data, "madeWith");
		if (!owns(userId, id) || !List.of("meshy", "own", "other").contains(made)) {
			return list(userId, NOTE_NOT_NOW);
		}
		String credit = "meshy".equals(made) ? MESHY_CREDIT : "other".equals(made) ? cut(data.get("credit"), 200) : "";
		return list(userId, dao.setModelMade(id, number(data, "form"), made, credit) ? NOTE_MODEL_SAVED : NOTE_NOT_NOW);
	}

	// A movement file arrives in pieces; the first must start like a binary FBX file.
	private AiCallResultDto motion(String userId, Map<String, Object> data) {
		String name = text(data, "name").trim();
		int size = number(data, "size");
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		byte[] bytes = bytes(data);
		if (!MOTION_NAME.matcher(name).matches() || bytes == null || bytes.length == 0 || size > MOTION_MAX || offset < 0 || offset + bytes.length > size) {
			return result("motion", "refused", NOTE_MOTION, new LinkedHashMap<>());
		}
		if (offset == 0) {
			if (bytes.length < FBX.length || !Arrays.equals(bytes, 0, FBX.length, FBX, 0, FBX.length)) {
				return result("motion", "refused", NOTE_MOTION, new LinkedHashMap<>());
			}
			List<IfWealthCharacterDao.Motion> kept = dao.findMotions(userId);
			if (kept.size() >= MOTIONS_MAX && kept.stream().noneMatch(m -> m.name().equalsIgnoreCase(name))) {
				return result("motion", "refused", NOTE_MOTIONS_FULL, new LinkedHashMap<>());
			}
			dao.saveMotion(userId, name, size, bytes);
		} else if (!dao.appendMotion(userId, name, size, offset, bytes)) {
			return result("motion", "refused", NOTE_MOTION, new LinkedHashMap<>());
		}
		return result("motion", "ok", "", map("have", offset + bytes.length));
	}

	// Kept as 'new' until "send", so a laptop cannot take it before its reference images arrived.
	private AiCallResultDto create(String userId, Map<String, Object> data) {
		String name = text(data, "name").replaceAll("\\s+", " ").trim();
		Map<String, Object> details = fields(data.get("details"));
		if (data.get("details") instanceof Map<?, ?> sent && sent.get("forms") instanceof List<?> asked) {
			List<Map<String, Object>> forms = new ArrayList<>();
			for (Object one : asked) {
				Map<String, Object> form = one instanceof Map<?, ?> values ? form(forms, values.get("name"), values.get("when"), values.get("look")) : null;
				if (form != null) {
					forms.add(form);
				}
			}
			if (!forms.isEmpty()) {
				details.put("forms", forms);
			}
		}
		if (!Boolean.TRUE.equals(data.get("confirmed"))) {
			return result("create", "refused", NOTE_RIGHT, new LinkedHashMap<>());
		}
		if (name.isEmpty() || name.length() > 40 || !details.containsKey("kind") || !details.containsKey("age")) {
			return result("create", "refused", NOTE_DETAILS, new LinkedHashMap<>());
		}
		if (dao.findCharacters(userId).size() >= CHARACTERS_MAX) {
			return result("create", "refused", NOTE_TOO_MANY, new LinkedHashMap<>());
		}
		String laptop = text(data, "laptopId");
		String id = dao.insertCharacter(userId, name, write(details), ID.matcher(laptop).matches() && dao.findJobs(userId).stream().anyMatch(j -> j.laptopId().equals(laptop)) ? laptop : null);
		dao.insertVersion(id, 1, "new", "");
		return result("create", "ok", "", map("id", id));
	}

	// The known fields only, each cut to 400 letters.
	private static Map<String, Object> fields(Object asked) {
		Map<String, Object> details = new LinkedHashMap<>();
		if (asked instanceof Map<?, ?> sent) {
			sent.forEach((key, value) -> {
				String kept = String.valueOf(value).trim();
				if (FIELDS.contains(String.valueOf(key)) && !kept.isEmpty()) {
					details.put(String.valueOf(key), kept.length() > 400 ? kept.substring(0, 400) : kept);
				}
			});
		}
		return details;
	}

	private IfWealthCharacterDao.Version latest(String userId, String id) {
		return dao.findVersions(userId).stream().filter(v -> v.characterId().equals(id)).reduce((first, second) -> second).orElse(null);
	}

	// Not while a laptop is building from them.
	private boolean open(String userId, String id) {
		IfWealthCharacterDao.Version latest = latest(userId, id);
		return latest != null && !"designing".equals(latest.state());
	}

	// The words change at once and the forms stay; a built character changes only when the owner asks for a new version.
	private AiCallResultDto edit(String userId, Map<String, Object> data) {
		String id = id(data, "id");
		String name = text(data, "name").replaceAll("\\s+", " ").trim();
		IfWealthCharacterDao.Character character = dao.findCharacters(userId).stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
		if (character == null || !open(userId, id)) {
			return result("edit", "refused", character == null ? NOTE_NOT_NOW : NOTE_WORKING, new LinkedHashMap<>());
		}
		Map<String, Object> details = fields(data.get("details"));
		boolean shown = details.containsKey("looks") || dao.findFiles(userId).stream().anyMatch(f -> f.characterId().equals(id) && f.version() == 0);
		if (name.isEmpty() || name.length() > 40 || !details.containsKey("kind") || !details.containsKey("age") || !shown) {
			return result("edit", "refused", NOTE_DETAILS, new LinkedHashMap<>());
		}
		Object forms = read(character.details()).get("forms");
		if (forms != null) {
			details.put("forms", forms);
		}
		dao.updateCharacter(userId, id, name, write(details));
		return list(userId, NOTE_EDITED);
	}

	// The last image stays unless the words say how the character looks.
	private AiCallResultDto unreference(String userId, Map<String, Object> data) {
		String id = id(data, "id");
		String kind = "ref" + number(data, "n");
		IfWealthCharacterDao.Character character = dao.findCharacters(userId).stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
		if (character == null || !REFERENCES.contains(kind) || !open(userId, id)) {
			return result("unref", "refused", character == null || !REFERENCES.contains(kind) ? NOTE_NOT_NOW : NOTE_WORKING, new LinkedHashMap<>());
		}
		boolean others = dao.findFiles(userId).stream().anyMatch(f -> f.characterId().equals(id) && f.version() == 0 && !f.kind().equals(kind));
		if (!others && !read(character.details()).containsKey("looks")) {
			return result("unref", "refused", NOTE_DETAILS, new LinkedHashMap<>());
		}
		dao.deleteReference(userId, id, kind);
		return result("unref", "ok", "", new LinkedHashMap<>());
	}

	private AiCallResultDto reference(String userId, Map<String, Object> data) {
		String id = id(data, "id");
		String kind = "ref" + number(data, "n");
		byte[] bytes = bytes(data);
		String mime = bytes == null ? null : mime(bytes);
		boolean fresh = open(userId, id);
		if (!fresh || !REFERENCES.contains(kind) || mime == null || !mime.startsWith("image/") || bytes.length > PICTURE_MAX) {
			return result("ref", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		dao.saveFile(id, 0, kind, mime, bytes);
		// A new image guides AI video until the owner unticks it.
		dao.saveForAi(userId, id, kind, true);
		return result("ref", "ok", "", new LinkedHashMap<>());
	}

	// Whether a reference image guides an AI video. The 3D design does not use this tick, so it can change in any state.
	private AiCallResultDto referenceAi(String userId, Map<String, Object> data) {
		String kind = "ref" + number(data, "n");
		boolean saved = REFERENCES.contains(kind) && dao.saveForAi(userId, id(data, "id"), kind, Boolean.TRUE.equals(data.get("on")));
		return list(userId, saved ? NOTE_JOBS : NOTE_NOT_NOW);
	}

	private AiCallResultDto picture(String userId, Map<String, Object> data) {
		String kind = text(data, "kind");
		IfWealthCharacterDao.Piece piece = kind.endsWith("model") ? null : dao.readFile(userId, id(data, "id"), number(data, "version"), kind, 0, (int) PICTURE_MAX);
		if (piece == null) {
			return result("file", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		Map<String, Object> answer = map("mime", piece.mime());
		answer.put("bytes", Base64.getEncoder().encodeToString(piece.bytes()));
		return result("file", "ok", "", answer);
	}

	// Asks a designer laptop for three AI clips of the character, drawn from the reference images ticked for AI video.
	private AiCallResultDto trial(String userId, Map<String, Object> data) {
		String id = id(data, "id");
		if (!owns(userId, id)) {
			return list(userId, NOTE_NOT_NOW);
		}
		if (aiReferences(userId, id).isEmpty()) {
			return list(userId, NOTE_TRIAL_REFS);
		}
		return list(userId, dao.startTrial(userId, id) ? NOTE_TRIAL_SENT : NOTE_TRIAL_MAKING);
	}

	// The owner's reference images of a character that may guide an AI video.
	// What the Agnes AI box shows: is a key saved, which model, and on request whether Agnes accepts the key.
	private AiCallResultDto agnesState(String call, boolean check) {
		boolean ready = agnes != null && agnes.ready();
		Map<String, Object> answer = map("ready", ready);
		answer.put("model", agnes == null ? "" : agnes.model());
		String note = "";
		if (check) {
			String said = ready ? agnes.check() : NOTE_AGNES_NO_KEY;
			answer.put("accepted", ready && said.isEmpty());
			note = ready && said.isEmpty() ? NOTE_AGNES_KEY_GOOD : ready ? NOTE_AGNES_KEY_BAD + said : said;
		}
		return result(call, "ok", note, answer);
	}

	// Gives the waiting trial of a character to Agnes AI: the first picture ticked for AI video goes to that service.
	private AiCallResultDto trialAgnes(String userId, Map<String, Object> data) {
		String id = id(data, "id");
		if (!owns(userId, id)) {
			return list(userId, NOTE_NOT_NOW);
		}
		if (agnes == null || !agnes.ready()) {
			return list(userId, NOTE_AGNES_NO_KEY);
		}
		IfWealthCharacterDao.FileInfo first = aiReferences(userId, id).stream().findFirst().orElse(null);
		IfWealthCharacterDao.Piece picture = first == null ? null : dao.readFile(userId, id, 0, first.kind(), 0, (int) PICTURE_MAX);
		if (picture == null || picture.bytes() == null || picture.bytes().length == 0) {
			return list(userId, NOTE_TRIAL_REFS);
		}
		if (!dao.claimServiceTrial(userId, id, AgnesTrialRunner.MAKER + ": starting")) {
			return list(userId, NOTE_AGNES_NONE);
		}
		agnes.start(id, picture.mime(), picture.bytes());
		return list(userId, NOTE_AGNES_STARTED);
	}

	private List<IfWealthCharacterDao.FileInfo> aiReferences(String userId, String id) {
		List<String> off = dao.findAiOff(userId);
		return dao.findFiles(userId).stream().filter(f -> id.equals(f.characterId()) && f.version() == 0 && REFERENCES.contains(f.kind()) && !off.contains(id + ":" + f.kind())).toList();
	}

	@Override
	public List<Map<String, Object>> aiBrief(String userId, List<String> ids) {
		List<IfWealthCharacterDao.Character> all = dao.findCharacters(userId);
		List<Map<String, Object>> brief = new ArrayList<>();
		for (String id : ids) {
			IfWealthCharacterDao.Character one = all.stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
			if (one == null) {
				continue;
			}
			Map<String, Object> map = map("id", id);
			map.put("name", one.name());
			map.put("details", read(one.details()));
			map.put("files", aiReferences(userId, id).stream().map(f -> Map.<String, Object>of("version", 0, "kind", f.kind(), "mime", f.mime(), "size", f.size())).toList());
			brief.add(map);
		}
		return brief;
	}

	private AiCallResultDto trialClip(String userId, Map<String, Object> data) {
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		IfWealthCharacterDao.Piece piece = offset < 0 ? null : dao.readTrialClip(userId, id(data, "id"), number(data, "n"), offset, CHUNK_MAX);
		if (piece == null || offset >= piece.size()) {
			return result("trial-clip", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		Map<String, Object> answer = map("bytes", Base64.getEncoder().encodeToString(piece.bytes()));
		answer.put("size", piece.size());
		return result("trial-clip", "ok", "", answer);
	}

	// The test clip is too large for one answer, so the screen asks for it a piece at a time.
	private AiCallResultDto clip(String userId, Map<String, Object> data) {
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		int form = number(data, "form");
		String kind = form == 2 || form == 3 ? "f" + form + "-clip" : "clip";
		IfWealthCharacterDao.Piece piece = offset < 0 ? null : dao.readFile(userId, id(data, "id"), number(data, "version"), kind, offset, CHUNK_MAX);
		if (piece == null || offset >= piece.size()) {
			return result("clip", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		Map<String, Object> answer = map("bytes", Base64.getEncoder().encodeToString(piece.bytes()));
		answer.put("size", piece.size());
		answer.put("mime", piece.mime());
		return result("clip", "ok", "", answer);
	}

	private AiCallResultDto decide(String userId, String call, Map<String, Object> data) {
		String id = id(data, "id");
		if ("delete".equals(call)) {
			return list(userId, dao.delete(userId, id) ? NOTE_DELETED : NOTE_NOT_NOW);
		}
		if ("takeback".equals(call)) {
			return list(userId, dao.takeBack(userId, id) ? NOTE_TAKEN_BACK : NOTE_NOT_NOW);
		}
		IfWealthCharacterDao.Version latest = latest(userId, id);
		if (latest == null) {
			return list(userId, NOTE_NOT_NOW);
		}
		if ("add-form".equals(call) || "remove-form".equals(call)) {
			return forms(userId, id, latest, "add-form".equals(call), data);
		}
		if ("send".equals(call)) {
			boolean described = read(dao.findCharacters(userId).stream().filter(c -> c.id().equals(id)).map(IfWealthCharacterDao.Character::details).findFirst().orElse("{}")).containsKey("looks")
					|| dao.findFiles(userId).stream().anyMatch(f -> f.characterId().equals(id) && f.version() == 0);
			if (!described) {
				return list(userId, NOTE_DETAILS);
			}
			return list(userId, dao.move(userId, id, latest.version(), "new", "pending") ? NOTE_SENT : NOTE_NOT_NOW);
		}
		if ("approve".equals(call)) {
			return list(userId, dao.move(userId, id, latest.version(), "check", "approved") ? NOTE_APPROVED : NOTE_NOT_NOW);
		}
		if ("changes".equals(call)) {
			String changes = text(data, "text").trim();
			if (changes.isEmpty()) {
				return list(userId, NOTE_CHANGES);
			}
			boolean open = "check".equals(latest.state()) || "approved".equals(latest.state());
			if (!open || latest.version() >= VERSIONS_MAX) {
				return list(userId, NOTE_NOT_NOW);
			}
			// An approved version stays approved, so videos keep using it until the new one is approved.
			dao.move(userId, id, latest.version(), "check", "replaced");
			dao.insertVersion(id, latest.version() + 1, "pending", changes.length() > 2000 ? changes.substring(0, 2000) : changes);
			return list(userId, NOTE_AGAIN);
		}
		throw new KarthiException(BaseError.INVALID_REQUEST);
	}

	// Adding a form to a character that was already built asks for a new version; the approved one stays.
	@SuppressWarnings("unchecked")
	private AiCallResultDto forms(String userId, String id, IfWealthCharacterDao.Version latest, boolean add, Map<String, Object> data) {
		IfWealthCharacterDao.Character character = dao.findCharacters(userId).stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
		if (character == null || "designing".equals(latest.state())) {
			return list(userId, NOTE_NOT_NOW);
		}
		Map<String, Object> details = new LinkedHashMap<>(read(character.details()));
		List<Map<String, Object>> forms = new ArrayList<>(details.get("forms") instanceof List<?> kept ? (List<Map<String, Object>>) kept : List.of());
		boolean built = "check".equals(latest.state()) || "approved".equals(latest.state());
		if (add) {
			Map<String, Object> form = form(forms, data.get("name"), data.get("when"), data.get("look"));
			if (form == null || (built && latest.version() >= VERSIONS_MAX)) {
				return list(userId, NOTE_FORM);
			}
			forms.add(form);
		} else {
			// Only the last one, so that the files of the others keep their numbers.
			if (forms.isEmpty()) {
				return list(userId, NOTE_NOT_NOW);
			}
			forms.remove(forms.size() - 1);
		}
		details.put("forms", forms);
		dao.updateDetails(userId, id, write(details));
		if (!add) {
			return list(userId, NOTE_FORM_REMOVED);
		}
		if (!built) {
			return list(userId, NOTE_FORM_KEPT);
		}
		dao.move(userId, id, latest.version(), "check", "replaced");
		dao.insertVersion(id, latest.version() + 1, "pending", "Add the \"" + forms.get(forms.size() - 1).get("name") + "\" form. Keep the other forms as they are.");
		return list(userId, NOTE_FORM_ADDED);
	}

	// A form to add beside these, or null when it cannot be added.
	private static Map<String, Object> form(List<Map<String, Object>> others, Object name, Object when, Object look) {
		String called = cut(name, 100).replaceAll("\\s+", " ");
		String different = cut(look, 400);
		boolean taken = "Normal".equalsIgnoreCase(called) || others.stream().anyMatch(one -> called.equalsIgnoreCase(String.valueOf(one.get("name"))));
		if (others.size() >= FORMS_MAX || called.isEmpty() || called.length() > 20 || different.isEmpty() || taken) {
			return null;
		}
		Map<String, Object> form = new LinkedHashMap<>();
		form.put("name", called);
		form.put("when", cut(when, 200));
		form.put("look", different);
		return form;
	}

	private static String cut(Object value, int max) {
		String text = value instanceof String s ? s.trim() : "";
		return text.length() > max ? text.substring(0, max) : text;
	}

	@Override
	public AiCallResultDto laptop(String userId, String laptopId, String call, Map<String, Object> data) {
		if ("character-list".equals(call)) {
			return approved(userId);
		}
		if ("character-fetch".equals(call)) {
			return fetch(userId, data);
		}
		if (dao.findJobs(userId).stream().noneMatch(j -> j.laptopId().equals(laptopId) && j.design())) {
			return result(call, "refused", NOTE_NOT_DESIGNER, new LinkedHashMap<>());
		}
		if ("design-motions".equals(call)) {
			return result(call, "ok", "", map("motions", motions(userId)));
		}
		if ("design-motion".equals(call)) {
			long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
			IfWealthCharacterDao.Piece piece = offset < 0 ? null : dao.readMotion(userId, id(data, "id"), offset, CHUNK_MAX);
			if (piece == null || offset >= piece.size()) {
				return result(call, "refused", NOTE_FILE, new LinkedHashMap<>());
			}
			Map<String, Object> answer = map("bytes", Base64.getEncoder().encodeToString(piece.bytes()));
			answer.put("size", piece.size());
			return result(call, "ok", "", answer);
		}
		if ("design-next".equals(call)) {
			return next(userId, laptopId);
		}
		if (call.startsWith("design-trial-")) {
			return trialWork(userId, laptopId, call, data);
		}
		String id = id(data, "id");
		int version = number(data, "version");
		if (!dao.holds(id, version, laptopId) || dao.findCharacters(userId).stream().noneMatch(c -> c.id().equals(id))) {
			return result(call, "refused", NOTE_NOT_YOURS, new LinkedHashMap<>());
		}
		switch (call) {
		case "design-progress":
			String progress = text(data, "text");
			dao.progress(id, version, laptopId, progress.length() > 200 ? progress.substring(0, 200) : progress);
			return result(call, "ok", "", new LinkedHashMap<>());
		case "design-chunk":
			return chunk(id, version, data);
		case "design-model":
			return ownerModel(userId, id, data);
		case "design-done":
			if (dao.fileSize(id, version, "front") == 0 || dao.fileSize(id, version, "model") == 0 || !formsSent(userId, id, version)) {
				return result(call, "refused", NOTE_INCOMPLETE, new LinkedHashMap<>());
			}
			String note = text(data, "note");
			dao.finish(id, version, laptopId, note.length() > 1000 ? note.substring(0, 1000) : note);
			return result(call, "ok", "", new LinkedHashMap<>());
		default:
			return result(call, "unknown_call", RenderServiceImple.NOTE_UNKNOWN, new LinkedHashMap<>());
		}
	}

	// A designer laptop's side of an AI video trial: take it, say how far it is, send the clips, finish.
	private AiCallResultDto trialWork(String userId, String laptopId, String call, Map<String, Object> data) {
		if ("design-trial-next".equals(call)) {
			String id = dao.claimTrial(userId, laptopId);
			IfWealthCharacterDao.Character character = id == null ? null : dao.findCharacters(userId).stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
			if (character == null) {
				return result(call, "ok", NOTE_NO_TRIAL, new LinkedHashMap<>());
			}
			Map<String, Object> answer = map("id", id);
			answer.put("name", character.name());
			answer.put("details", read(character.details()));
			answer.put("files", aiReferences(userId, id).stream().map(f -> Map.<String, Object>of("version", 0, "kind", f.kind(), "mime", f.mime(), "size", f.size())).toList());
			return result(call, "ok", "", answer);
		}
		String id = id(data, "id");
		if (!dao.holdsTrial(id, laptopId) || !owns(userId, id)) {
			return result(call, "refused", NOTE_NOT_YOUR_TRIAL, new LinkedHashMap<>());
		}
		switch (call) {
		case "design-trial-progress":
			dao.trialProgress(id, laptopId, cut(data.get("text"), 200));
			return result(call, "ok", "", new LinkedHashMap<>());
		case "design-trial-chunk":
			return trialChunk(id, data);
		case "design-trial-done":
			// No clip at all is a trial that failed; the note says why.
			boolean any = false;
			for (int n = 1; n <= TRIAL_CLIPS; n++) {
				any = any || dao.trialClipSize(id, n) > 0;
			}
			dao.finishTrial(id, laptopId, any ? "done" : "failed", cut(data.get("note"), 1000), write(measured(data.get("result"))));
			return result(call, "ok", "", new LinkedHashMap<>());
		default:
			return result(call, "unknown_call", RenderServiceImple.NOTE_UNKNOWN, new LinkedHashMap<>());
		}
	}

	// One piece of a trial clip. The first piece must be an MP4; nothing else is taken.
	private AiCallResultDto trialChunk(String id, Map<String, Object> data) {
		int n = number(data, "n");
		long offset = data.get("offset") instanceof Number sent ? sent.longValue() : -1;
		byte[] bytes = bytes(data);
		if (n < 1 || n > TRIAL_CLIPS || bytes == null || bytes.length == 0 || offset < 0 || offset + bytes.length > TRIAL_CLIP_MAX) {
			return result("design-trial-chunk", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		if (offset == 0) {
			if (!"video/mp4".equals(mime(bytes))) {
				return result("design-trial-chunk", "refused", NOTE_FILE, new LinkedHashMap<>());
			}
			dao.saveTrialClip(id, n, bytes);
		} else if (!dao.appendTrialClip(id, n, offset, bytes) && dao.trialClipSize(id, n) != offset + bytes.length) {
			return result("design-trial-chunk", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		return result("design-trial-chunk", "ok", "", map("have", offset + bytes.length));
	}

	// What the laptop measured, kept by name only: short texts, plain numbers, and one line for each clip.
	static Map<String, Object> measured(Object sent) {
		Map<String, Object> kept = new LinkedHashMap<>();
		if (!(sent instanceof Map<?, ?> given)) {
			return kept;
		}
		for (String name : TRIAL_TEXTS) {
			String text = cut(given.get(name), name.equals("fewerPictures") ? 300 : 80);
			if (!text.isEmpty()) {
				kept.put(name, text);
			}
		}
		for (String name : TRIAL_NUMBERS) {
			if (plain(given.get(name))) {
				kept.put(name, given.get(name));
			}
		}
		List<Map<String, Object>> clips = new ArrayList<>();
		if (given.get("clips") instanceof List<?> list) {
			for (Object each : list) {
				if (clips.size() == TRIAL_CLIPS || !(each instanceof Map<?, ?> clip)) {
					continue;
				}
				Map<String, Object> one = new LinkedHashMap<>();
				for (String name : CLIP_NUMBERS) {
					if (plain(clip.get(name))) {
						one.put(name, clip.get(name));
					}
				}
				String shot = cut(clip.get("shot"), 200), weak = cut(clip.get("weak"), 300);
				if (!shot.isEmpty()) {
					one.put("shot", shot);
				}
				if (!weak.isEmpty()) {
					one.put("weak", weak);
				}
				clips.add(one);
			}
		}
		kept.put("clips", clips);
		return kept;
	}

	// A number that is a real amount: not negative, not endless, at most a million.
	private static boolean plain(Object value) {
		return value instanceof Number n && !Double.isNaN(n.doubleValue()) && n.doubleValue() >= 0 && n.doubleValue() <= 1_000_000;
	}

	// One part of the owner's model, for the laptop that holds this design.
	private AiCallResultDto ownerModel(String userId, String id, Map<String, Object> data) {
		int form = number(data, "form");
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		IfWealthCharacterDao.Model model = dao.findModels(userId).stream().filter(m -> m.characterId().equals(id) && m.form() == form).findFirst().orElse(null);
		byte[] bytes = model == null || offset < 0 || offset >= model.size() || offset % MODEL_PART != 0 ? null : dao.modelPart(id, form, (int) (offset / MODEL_PART));
		if (bytes == null) {
			return result("design-model", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		Map<String, Object> answer = map("bytes", Base64.getEncoder().encodeToString(bytes));
		answer.put("size", model.size());
		return result("design-model", "ok", "", answer);
	}

	private boolean formsSent(String userId, String id, int version) {
		Object forms = dao.findCharacters(userId).stream().filter(c -> c.id().equals(id)).findFirst().map(c -> read(c.details()).get("forms")).orElse(null);
		int count = forms instanceof List<?> list ? list.size() : 0;
		for (int form = 2; form < 2 + count; form++) {
			if (dao.fileSize(id, version, "f" + form + "-front") == 0) {
				return false;
			}
		}
		return true;
	}

	private AiCallResultDto next(String userId, String laptopId) {
		String taken = dao.claim(userId, laptopId);
		if (taken == null) {
			return result("design-next", "ok", NOTE_NOTHING, new LinkedHashMap<>());
		}
		String id = taken.substring(0, taken.indexOf(':'));
		int version = Integer.parseInt(taken.substring(taken.indexOf(':') + 1));
		IfWealthCharacterDao.Character character = dao.findCharacters(userId).stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
		Map<String, Object> answer = map("id", id);
		answer.put("version", version);
		answer.put("name", character.name());
		answer.put("details", read(character.details()));
		answer.put("changes", dao.findVersions(userId).stream().filter(v -> v.characterId().equals(id) && v.version() == version).map(IfWealthCharacterDao.Version::changes).findFirst().orElse(""));
		// The owner's images, and what the version before looked like.
		answer.put("files", dao.findFiles(userId).stream().filter(f -> f.characterId().equals(id) && (f.version() == 0 || f.version() == version - 1))
				.map(f -> Map.<String, Object>of("version", f.version(), "kind", f.kind(), "mime", f.mime(), "size", f.size())).toList());
		answer.put("models", models(dao.findModels(userId), id));
		return result("design-next", "ok", "", answer);
	}

	private AiCallResultDto chunk(String id, int version, Map<String, Object> data) {
		String kind = text(data, "kind");
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		byte[] bytes = bytes(data);
		Matcher named = FORM_FILE.matcher(kind);
		String base = named.matches() ? named.group(2) : "";
		long max = "model".equals(base) ? MODEL_MAX : "clip".equals(base) ? CLIP_MAX : PICTURE_MAX;
		if (!RESULTS.contains(base) || bytes == null || bytes.length == 0 || offset < 0 || offset + bytes.length > max) {
			return result("design-chunk", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		if (offset == 0) {
			// The first piece says what the file is: a picture, a glTF model or an MP4 clip. Nothing that can run is taken.
			String mime = mime(bytes);
			boolean right = mime != null && switch (base) {
			case "model" -> "model/gltf-binary".equals(mime);
			case "clip" -> "video/mp4".equals(mime);
			default -> mime.startsWith("image/");
			};
			if (!right) {
				return result("design-chunk", "refused", NOTE_FILE, new LinkedHashMap<>());
			}
			dao.saveFile(id, version, kind, mime, bytes);
		} else if (!dao.appendFile(id, version, kind, offset, bytes) && dao.fileSize(id, version, kind) != offset + bytes.length) {
			return result("design-chunk", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		return result("design-chunk", "ok", "", map("have", offset + bytes.length));
	}

	private AiCallResultDto approved(String userId) {
		List<IfWealthCharacterDao.Version> versions = dao.findVersions(userId);
		List<IfWealthCharacterDao.FileInfo> files = dao.findFiles(userId);
		List<IfWealthCharacterDao.Link> links = dao.findChannels(userId);
		List<IfWealthCharacterDao.Model> models = dao.findModels(userId);
		List<Map<String, Object>> list = dao.findCharacters(userId).stream().map(c -> {
			int version = versions.stream().filter(v -> v.characterId().equals(c.id()) && "approved".equals(v.state())).mapToInt(IfWealthCharacterDao.Version::version).max().orElse(0);
			int size = files.stream().filter(f -> f.characterId().equals(c.id()) && f.version() == version && "model".equals(f.kind())).mapToInt(IfWealthCharacterDao.FileInfo::size).findFirst().orElse(0);
			List<String> channels = links.stream().filter(l -> c.id().equals(l.characterId())).map(IfWealthCharacterDao.Link::channelId).toList();
			List<Map<String, Object>> parts = files.stream().filter(f -> f.characterId().equals(c.id()) && f.version() == version).map(f -> Map.<String, Object>of("kind", f.kind(), "size", f.size())).toList();
			// Lines a video that shows this character must carry in its description.
			List<String> credits = models.stream().filter(m -> c.id().equals(m.characterId()) && !m.credit().isEmpty()).map(IfWealthCharacterDao.Model::credit).distinct().toList();
			return Map.<String, Object>of("id", c.id(), "name", c.name(), "version", version, "size", size, "channels", channels, "details", read(c.details()), "files", parts, "credits", credits);
		}).filter(m -> (int) m.get("version") > 0).toList();
		return result("character-list", "ok", "", map("characters", list));
	}

	private AiCallResultDto fetch(String userId, Map<String, Object> data) {
		long offset = data.get("offset") instanceof Number n ? n.longValue() : -1;
		IfWealthCharacterDao.Piece piece = offset < 0 ? null : dao.readFile(userId, id(data, "id"), number(data, "version"), text(data, "kind"), offset, CHUNK_MAX);
		if (piece == null || offset >= piece.size()) {
			return result("character-fetch", "refused", NOTE_FILE, new LinkedHashMap<>());
		}
		Map<String, Object> answer = map("bytes", Base64.getEncoder().encodeToString(piece.bytes()));
		answer.put("size", piece.size());
		return result("character-fetch", "ok", "", answer);
	}

	// What the first bytes say the file is, or null.
	static String mime(byte[] b) {
		if (b.length > 8 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff) {
			return "image/jpeg";
		}
		if (b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
			return "image/png";
		}
		if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
			return "image/webp";
		}
		if (b.length > 12 && b[0] == 'g' && b[1] == 'l' && b[2] == 'T' && b[3] == 'F') {
			return "model/gltf-binary";
		}
		if (b.length > 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
			return "video/mp4";
		}
		return null;
	}

	private static byte[] bytes(Map<String, Object> data) {
		String sent = text(data, "bytes");
		if (sent.length() > CHUNK_MAX / 3 * 4 + 8) {
			return null;
		}
		try {
			return Base64.getDecoder().decode(sent);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static String text(Map<String, Object> data, String name) {
		return data.get(name) instanceof String s ? s : "";
	}

	// An id that is not one becomes one that matches nothing, so no query is ever given free text for it.
	private static String id(Map<String, Object> data, String name) {
		String id = text(data, name);
		return ID.matcher(id).matches() ? id : "00000000-0000-0000-0000-000000000000";
	}

	private static int number(Map<String, Object> data, String name) {
		return data.get(name) instanceof Number n ? n.intValue() : 0;
	}

	private static Map<String, Object> read(String json) {
		try {
			return JSON.readValue(json, MAP);
		} catch (IOException e) {
			return Map.of();
		}
	}

	private static String write(Map<String, Object> details) {
		try {
			return JSON.writeValueAsString(details);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Map<String, Object> map(String name, Object value) {
		Map<String, Object> data = new LinkedHashMap<>();
		data.put(name, value);
		return data;
	}

	private static AiCallResultDto result(String call, String code, String note, Map<String, Object> data) {
		AiCallResultDto result = new AiCallResultDto();
		result.setCall(call);
		result.setOk("ok".equals(code));
		result.setCode(code);
		result.setNote(note);
		result.setData(data);
		return result;
	}
}
