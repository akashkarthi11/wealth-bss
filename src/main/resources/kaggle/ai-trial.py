# Wealth AI video trial. Started by the Wealth app on Kaggle: takes the waiting AI trial of one character,
# makes one 5-second clip of it with the model the owner chose, sends the clip back, then stops by itself.
# It holds the session's render key; nothing is printed or left in the output folder.
import glob, json, os, shutil, subprocess, sys, threading, time, urllib.error, urllib.request

SITE = "@@SITE@@"
CHOSEN = "@@MODEL@@"     # the number of one model below
HOME = "/tmp/wealth"
LIMIT_MINUTES = 240      # the whole trial
CLIP_MINUTES = 75        # one clip
NEED_GB = 30
AREA = 832 * 480         # about 480p for every model, so the minutes can be compared
NEGATIVE = "blurry, low quality, distorted face, extra fingers, deformed hands, text, watermark, still picture"
SHOT = "The face: head turn, blink, small smile"
WORDS = ("The person turns the head slowly to one side and back, blinks once and smiles a little. "
         "The camera does not move. The face, the hair and the clothes stay exactly the same. Realistic, cinematic light.")
UMT5 = [("Comfy-Org/Wan_2.2_ComfyUI_Repackaged", ["text_encoders/", "umt5_xxl_fp8"]), ("Comfy-Org/Wan_2.1_ComfyUI_repackaged", ["text_encoders/", "umt5_xxl_fp8"])]

# The models to choose from. files: key -> (ComfyUI folder, places to look: repo and the words its path must hold; the last name in the list wins).
MODELS = [
    {"n": 1, "name": "LTX-Video 2B", "licence": "LTX-Video open weights licence", "graph": "ltx", "fps": 24, "frames": 121, "grid": 32, "seed": 11,
     "files": {"model": ("checkpoints", [("Lightricks/LTX-Video", ["2b", "distilled", ".safetensors"]), ("Lightricks/LTX-Video", ["2b", ".safetensors"])]),
               "text": ("text_encoders", [("Comfy-Org/mochi_preview_repackaged", ["text_encoders/", "t5xxl_fp8"]), ("comfyanonymous/flux_text_encoders", ["t5xxl_fp8"])])}},
    {"n": 2, "name": "Wan 2.1 Fun 1.3B InP", "licence": "Apache 2.0", "graph": "wan21", "fps": 16, "frames": 81, "grid": 16, "seed": 22,
     "files": {"model": ("diffusion_models", [("Comfy-Org/Wan_2.1_ComfyUI_repackaged", ["diffusion_models/", "fun_inp_1.3b"])]),
               "vision": ("clip_vision", [("Comfy-Org/Wan_2.1_ComfyUI_repackaged", ["clip_vision/", "clip_vision_h"])]),
               "vae": ("vae", [("Comfy-Org/Wan_2.1_ComfyUI_repackaged", ["vae/", "wan_2.1_vae"])]),
               "text": ("text_encoders", UMT5)}},
    {"n": 3, "name": "Wan 2.2 TI2V-5B", "licence": "Apache 2.0", "graph": "wan22", "fps": 24, "frames": 121, "grid": 32, "seed": 33,
     "files": {"model": ("diffusion_models", [("Comfy-Org/Wan_2.2_ComfyUI_Repackaged", ["diffusion_models/", "ti2v_5b"])]),
               "vae": ("vae", [("Comfy-Org/Wan_2.2_ComfyUI_Repackaged", ["vae/", "wan2.2_vae"])]),
               "text": ("text_encoders", UMT5)}},
]
# Only the chosen one is fetched and run; its clip is clip 1.
MODELS = [dict(model, n=1) for model in MODELS if str(model["n"]) == CHOSEN]

START = time.time()
state = {"folder": "", "percent": 0, "notes": []}
result = {"clips": []}


def say(text):
    print("[%5ds] %s" % (time.time() - START, text), flush=True)


def sh(line, cwd=None, check=True, quiet=False):
    if not quiet:
        say("+ " + line)
    done = subprocess.run(line, shell=True, cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if check and done.returncode != 0:
        raise RuntimeError("failed (%d): %s\n%s" % (done.returncode, line, (done.stdout or "").strip()[-600:]))
    return done.stdout or ""


def farm(words, check=True, quiet=False):
    return sh("node cartoon/farm.js " + words, cwd=HOME + "/cartoon-kit", check=check, quiet=quiet)


def progress(percent, left, step):
    # The percent never goes down.
    state["percent"] = max(state["percent"], int(percent))
    if state["folder"]:
        farm('trial progress "%s" %d %d "%s"' % (state["folder"], state["percent"], max(0, int(left)), step.replace('"', "'")[:120]), check=False, quiet=True)
    say("%d%% %s" % (state["percent"], step))


def heartbeat():
    # The app ends a session it does not hear from.
    while True:
        time.sleep(90)
        farm("health", check=False, quiet=True)


def card_memory():
    try:
        return int(sh("nvidia-smi --query-gpu=memory.used --format=csv,noheader,nounits -i 0", check=False, quiet=True).strip().splitlines()[0])
    except (ValueError, IndexError):
        return 0


def roomy():
    # /kaggle/working holds about 20 GB and is kept as output, so the models go elsewhere.
    best, most = None, 0
    for folder in ("/kaggle/tmp", "/tmp"):
        try:
            os.makedirs(folder, exist_ok=True)
            free = shutil.disk_usage(folder).free / 2 ** 30
        except OSError:
            continue
        say("%s: %.0f GB free" % (folder, free))
        if free > most:
            best, most = folder, free
    if most < NEED_GB:
        raise RuntimeError("not enough disk: %.0f GB free, %d GB needed" % (most, NEED_GB))
    result["diskGb"] = round(most)
    return os.path.join(best, "wealth-ai")


def fetch(comfy, model):
    from huggingface_hub import hf_hub_download, list_repo_files
    names = {}
    for key, (folder, places) in model["files"].items():
        path = repo = None
        for place, words in places:
            try:
                # A main model packed as fp8 may need its own loader, so the plain file is taken.
                found = [p for p in list_repo_files(place) if all(w.lower() in p.lower() for w in words) and "lora" not in p.lower() and not (key == "model" and "fp8" in p.lower())]
            except Exception as fault:
                state["notes"].append("%s: %s could not be listed (%s)" % (model["name"], place, type(fault).__name__))
                continue
            if found:
                repo, path = place, sorted(found)[-1]
                break
        if not path:
            raise RuntimeError("no %s file found for %s" % (key, model["name"]))
        target = os.path.join(comfy, "models", folder, os.path.basename(path))
        if not os.path.exists(target):
            local = hf_hub_download(repo, path, local_dir=os.path.join(comfy, "fetched"))
            os.makedirs(os.path.dirname(target), exist_ok=True)
            os.symlink(local, target)
            say("%s %s: %s (%.1f GB)" % (model["name"], key, path, os.path.getsize(local) / 2 ** 30))
        names[key] = os.path.basename(path)
    return names


def call(path, body=None):
    request = urllib.request.Request("http://127.0.0.1:8188" + path, data=None if body is None else json.dumps(body).encode(), headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=120) as answer:
            return json.loads(answer.read() or b"{}")
    except urllib.error.HTTPError as fault:
        raise RuntimeError("ComfyUI %d: %s" % (fault.code, fault.read().decode("utf-8", "replace")[-700:]))


def fit(graph):
    # Makes the graph match this ComfyUI: fills inputs it asks for with their usual value and drops ones it does not know.
    for node in graph.values():
        kind = node["class_type"]
        info = call("/object_info/" + kind).get(kind)
        if not info:
            raise RuntimeError("this ComfyUI has no node " + kind)
        required, optional = info["input"].get("required", {}), info["input"].get("optional", {})
        for name in list(node["inputs"]):
            if name not in required and name not in optional:
                del node["inputs"][name]
        for name, spec in required.items():
            more = spec[1] if len(spec) > 1 and isinstance(spec[1], dict) else {}
            choices = spec[0] if isinstance(spec[0], list) else more.get("options")
            if name in node["inputs"]:
                given = node["inputs"][name]
                if choices and not isinstance(given, list) and given not in choices:
                    raise RuntimeError("%s.%s: %r is not offered (%s)" % (kind, name, given, ", ".join(map(str, choices[:12]))))
            elif "default" in more:
                node["inputs"][name] = more["default"]
            elif choices:
                node["inputs"][name] = choices[0]
            else:
                raise RuntimeError("%s needs %s" % (kind, name))
    return graph


def graph_of(model, names, picture, width, height, prefix):
    seed, frames, text = model["seed"], model["frames"], {"clip": ["2", 0]}
    tail = {"12": {"class_type": "VAEDecode", "inputs": {"samples": ["11", 0], "vae": ["5", 0]}},
            "13": {"class_type": "SaveImage", "inputs": {"images": ["12", 0], "filename_prefix": prefix}}}
    if model["graph"] == "ltx":
        steps, cfg = (8, 1.0) if "distilled" in names["model"].lower() else (30, 3.0)
        model["steps"] = steps
        return dict(tail, **{
            "1": {"class_type": "CheckpointLoaderSimple", "inputs": {"ckpt_name": names["model"]}},
            "2": {"class_type": "CLIPLoader", "inputs": {"clip_name": names["text"], "type": "ltxv"}},
            "3": {"class_type": "CLIPTextEncode", "inputs": dict(text, text=WORDS)},
            "4": {"class_type": "CLIPTextEncode", "inputs": dict(text, text=NEGATIVE)},
            "7": {"class_type": "LoadImage", "inputs": {"image": picture}},
            "6": {"class_type": "LTXVImgToVideo", "inputs": {"positive": ["3", 0], "negative": ["4", 0], "vae": ["1", 2], "image": ["7", 0], "width": width, "height": height, "length": frames, "batch_size": 1}},
            "8": {"class_type": "LTXVConditioning", "inputs": {"positive": ["6", 0], "negative": ["6", 1], "frame_rate": model["fps"]}},
            "9": {"class_type": "ModelSamplingLTXV", "inputs": {"model": ["1", 0], "max_shift": 2.05, "base_shift": 0.95, "latent": ["6", 2]}},
            "10": {"class_type": "LTXVScheduler", "inputs": {"steps": steps, "max_shift": 2.05, "base_shift": 0.95, "stretch": True, "terminal": 0.1, "latent": ["6", 2]}},
            "14": {"class_type": "KSamplerSelect", "inputs": {"sampler_name": "euler"}},
            "11": {"class_type": "SamplerCustom", "inputs": {"model": ["9", 0], "add_noise": True, "noise_seed": seed, "cfg": cfg, "positive": ["8", 0], "negative": ["8", 1],
                                                           "sampler": ["14", 0], "sigmas": ["10", 0], "latent_image": ["6", 2]}},
            "12": {"class_type": "VAEDecode", "inputs": {"samples": ["11", 0], "vae": ["1", 2]}},
        })
    model["steps"] = 20
    common = dict(tail, **{
        "1": {"class_type": "UNETLoader", "inputs": {"unet_name": names["model"], "weight_dtype": "default"}},
        "2": {"class_type": "CLIPLoader", "inputs": {"clip_name": names["text"], "type": "wan"}},
        "3": {"class_type": "CLIPTextEncode", "inputs": dict(text, text=WORDS)},
        "4": {"class_type": "CLIPTextEncode", "inputs": dict(text, text=NEGATIVE)},
        "5": {"class_type": "VAELoader", "inputs": {"vae_name": names["vae"]}},
        "7": {"class_type": "LoadImage", "inputs": {"image": picture}},
        "10": {"class_type": "ModelSamplingSD3", "inputs": {"model": ["1", 0], "shift": 8.0}},
    })
    sampler = {"model": ["10", 0], "seed": seed, "steps": 20, "sampler_name": "uni_pc", "scheduler": "simple", "denoise": 1.0}
    if model["graph"] == "wan21":
        return dict(common, **{
            "6": {"class_type": "CLIPVisionLoader", "inputs": {"clip_name": names["vision"]}},
            "8": {"class_type": "CLIPVisionEncode", "inputs": {"clip_vision": ["6", 0], "image": ["7", 0], "crop": "none"}},
            "9": {"class_type": "WanFunInpaintToVideo", "inputs": {"positive": ["3", 0], "negative": ["4", 0], "vae": ["5", 0], "width": width, "height": height, "length": frames, "batch_size": 1,
                                                                   "clip_vision_output": ["8", 0], "start_image": ["7", 0]}},
            "11": {"class_type": "KSampler", "inputs": dict(sampler, cfg=6.0, positive=["9", 0], negative=["9", 1], latent_image=["9", 2])},
        })
    return dict(common, **{
        "9": {"class_type": "Wan22ImageToVideoLatent", "inputs": {"vae": ["5", 0], "width": width, "height": height, "length": frames, "batch_size": 1, "start_image": ["7", 0]}},
        "11": {"class_type": "KSampler", "inputs": dict(sampler, cfg=5.0, positive=["3", 0], negative=["4", 0], latent_image=["9", 0])},
    })


def size_of(path, grid):
    from PIL import Image
    with Image.open(path) as picture:
        shape = picture.width / picture.height
    width = max(grid, round((AREA * shape) ** 0.5 / grid) * grid)
    return width, max(grid, round(width / shape / grid) * grid)


def make(comfy, model, picture, base, share):
    clip = {"n": model["n"], "shot": ("%s: %s" % (model["name"], SHOT))[:200], "seconds": round(model["frames"] / model["fps"]), "pictures": model["frames"], "picturesASecond": model["fps"]}
    peak, watching, began = [0], [True], time.time()

    def watch():
        while watching[0]:
            peak[0] = max(peak[0], card_memory())
            time.sleep(5)

    try:
        progress(base, 0, model["name"] + ": downloading the model")
        names = fetch(comfy, model)
        width, height = size_of(os.path.join(comfy, "input", picture), model["grid"])
        prefix = "trial%d" % model["n"]
        for old in glob.glob(os.path.join(comfy, "output", prefix + "_*")):
            os.remove(old)
        call("/free", {"unload_models": True, "free_memory": True})
        graph = fit(graph_of(model, names, picture, width, height, prefix))
        threading.Thread(target=watch, daemon=True).start()
        began = time.time()
        progress(base + share * 0.4, 0, "%s: making the clip, %dx%d" % (model["name"], width, height))
        prompt = call("/prompt", {"prompt": graph})["prompt_id"]
        while True:
            time.sleep(10)
            status = (call("/history/" + prompt).get(prompt) or {}).get("status", {})
            if status.get("completed"):
                break
            if status.get("status_str") == "error":
                raise RuntimeError("ComfyUI: " + json.dumps(status.get("messages", []))[-700:])
            if time.time() - began > CLIP_MINUTES * 60 or time.time() - START > LIMIT_MINUTES * 60:
                call("/interrupt", {})
                raise RuntimeError("stopped after %d minutes, not finished" % ((time.time() - began) / 60))
        minutes = round((time.time() - began) / 60, 1)
        target = os.path.join(state["folder"], "clip-%d.mp4" % model["n"])
        sh('ffmpeg -y -loglevel error -framerate %d -i "%s/output/%s_%%05d_.png" -c:v libx264 -crf 18 -pix_fmt yuv420p -an "%s"' % (model["fps"], comfy, prefix, target))
        clip.update(minutes=minutes, peakMemoryGb=round(peak[0] / 1024, 1), weak="Not judged: made by a script on Kaggle, %dx%d, %d steps." % (width, height, model["steps"]))
        result["clips"].append(clip)
        result["size"] = "%dx%d" % (width, height)
        say("clip %d done in %s minutes" % (model["n"], minutes))
    except Exception as fault:
        state["notes"].append("%s failed: %s" % (model["name"], str(fault)[-260:]))
        say(state["notes"][-1])
    finally:
        watching[0] = False


def main():
    os.makedirs(HOME, exist_ok=True)
    os.chdir(HOME)
    cards = [line.strip() for line in sh("nvidia-smi --query-gpu=name,memory.total --format=csv,noheader || true", check=False).splitlines() if "," in line]
    sh("curl -fsSL https://nodejs.org/dist/v22.12.0/node-v22.12.0-linux-x64.tar.gz | tar -xz")
    os.environ["PATH"] = HOME + "/node-v22.12.0-linux-x64/bin:" + os.environ["PATH"]
    sh("command -v ffmpeg > /dev/null || apt-get install -y -qq ffmpeg > apt.log 2>&1")
    sh("curl -fsSL -o get.mjs " + SITE + "/cartoon-kit/get.mjs && node get.mjs")
    os.environ.update(RENDER_KEY="@@KEY@@", FFMPEG="ffmpeg", FARM_HOME=HOME + "/.farm")
    farm("setup " + SITE)
    farm("trial next", quiet=True)
    folders = sorted(glob.glob(HOME + "/cartoon-kit/trial/*/brief.json"), key=os.path.getmtime)
    if not folders:
        say("No AI trial is waiting.")
        return
    state["folder"] = os.path.dirname(folders[-1])
    threading.Thread(target=heartbeat, daemon=True).start()
    progress(1, 40, "Kaggle has the trial; checking the machine")
    pictures = sorted(glob.glob(state["folder"] + "/ref[1-3].*"))
    if not pictures:
        raise RuntimeError("no reference image came with the trial")
    if not cards:
        raise RuntimeError("Kaggle gave no graphics card")
    result.update(card=cards[0].split(",")[0].strip()[:80], memory=cards[0].split(",")[1].strip()[:80], ram=sh("free -g | awk 'NR==2{print $2\" GB\"}'", check=False, quiet=True).strip()[:80])
    comfy = os.path.join(roomy(), "ComfyUI")
    began = time.time()
    progress(2, 40, "Installing ComfyUI")
    os.makedirs(os.path.dirname(comfy), exist_ok=True)
    sh("git clone -q --depth 1 https://github.com/comfyanonymous/ComfyUI " + comfy)
    sh(sys.executable + " -m pip install -q -r requirements.txt huggingface_hub", cwd=comfy)
    result["software"] = ("ComfyUI " + sh("git rev-parse --short HEAD", cwd=comfy, quiet=True).strip())[:80]
    os.makedirs(os.path.join(comfy, "input"), exist_ok=True)
    picture = "start" + os.path.splitext(pictures[0])[1]
    shutil.copy(pictures[0], os.path.join(comfy, "input", picture))
    # One card only, so the numbers are for a single card.
    server = subprocess.Popen([sys.executable, "main.py", "--listen", "127.0.0.1", "--port", "8188", "--disable-auto-launch"], cwd=comfy,
                              env=dict(os.environ, CUDA_VISIBLE_DEVICES="0"), stdout=open(HOME + "/comfy.log", "w"), stderr=subprocess.STDOUT)
    try:
        for _ in range(90):
            try:
                call("/system_stats")
                break
            except Exception:
                if server.poll() is not None:
                    raise RuntimeError("ComfyUI stopped while starting: " + open(HOME + "/comfy.log").read()[-400:])
                time.sleep(4)
        else:
            raise RuntimeError("ComfyUI did not answer in 6 minutes")
        result["installMinutes"] = round((time.time() - began) / 60, 1)
        for index, model in enumerate(MODELS):
            if time.time() - START > LIMIT_MINUTES * 60:
                state["notes"].append(model["name"] + " not tried: the time limit was reached")
                continue
            make(comfy, model, picture, 5 + index * 30, 90)
    finally:
        server.terminate()


try:
    main()
except Exception as fault:
    state["notes"].append("The trial stopped: " + str(fault)[-400:])
    say(state["notes"][-1])
if state["folder"]:
    made = [c["shot"].split(":")[0] for c in result["clips"]]
    result["model"] = ", ".join(made)[:80] if made else "none"
    result["fewerPictures"] = "Not measured on Kaggle. Each clip is one try, on one card, at about 480p."
    words = "Made on Kaggle by a script; nobody watched the clips. Models: " + "; ".join("%s (%s)" % (m["name"], m["licence"]) for m in MODELS) + ". " + " ".join(state["notes"])
    with open(os.path.join(state["folder"], "result.json"), "w", encoding="utf-8") as file:
        json.dump(result, file)
    with open(os.path.join(state["folder"], "note.txt"), "w", encoding="utf-8") as file:
        file.write(words[:1000])
    progress(96, 1, "Sending the clips")
    try:
        farm('trial send "%s"' % state["folder"])
    except Exception as fault:
        say("sending failed: " + str(fault)[-300:])
say("finished")
