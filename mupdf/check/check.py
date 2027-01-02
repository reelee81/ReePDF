#!/usr/bin/env python3
import argparse
import concurrent.futures
import difflib
import fnmatch
import html
import json
import os
import random
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import time
import zlib
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
WORK = Path(os.environ.get("MUPDF_CHECK_WORK", ROOT / "work" / "mupdf_build" / "check"))
PHONE_FLAGS = "-DTOFU_NOTO -DTOFU_CJK -DTOFU_SIL -DAA_BITS=8 -DFZ_ENABLE_BARCODE=0"
MAKE_FLAGS = ["HAVE_X11=no", "HAVE_GLUT=no", "HAVE_CURL=no", "HAVE_LIBCRYPTO=no", "XCFLAGS=" + PHONE_FLAGS]
SANITIZE = ["-fsanitize=undefined", "-fsanitize=address", "-fsanitize=leak"]
SUPPRESSIONS = HERE / "ubsan.supp"
PASSWORDS = HERE / "passwords"
SAVES = HERE / "save"
FEATURES = ["progressive", "dct", "jpx", "jbig2", "shade", "icc"]
FIELDS = ["error", "crash", "full", "text", "lines"]
UBSAN = re.compile(r"^(?P<file>[^\s:][^:]*):(?P<line>\d+):(?P<column>\d+): runtime error: (?P<message>.*)$")
SANITIZER_ERROR = re.compile(r"(ERROR|SUMMARY): (AddressSanitizer|LeakSanitizer)\b")
NUMBER = re.compile(r"0x[0-9a-fA-F]+|-?\b\d+(?:\.\d+)?(?:e[-+]?\d+)?\b")


def fail(message):
    print(f"error: {message}", file=sys.stderr)
    sys.exit(1)


def build_info(name):
    path = WORK / name
    info = path / "info.json"
    if not info.is_file():
        fail(f"no build named {name} in {WORK}; build it first")
    return path, json.loads(info.read_text(encoding="utf-8"))


def environment(info, halt=False):
    env = dict(os.environ)
    if info["mode"] == "sanitize":
        env["ASAN_OPTIONS"] = "detect_leaks=1:halt_on_error=1:abort_on_error=0:allocator_may_return_null=1"
        env["UBSAN_OPTIONS"] = (f"print_stacktrace={int(halt)}:halt_on_error={int(halt)}"
                                f":suppressions={SUPPRESSIONS}")
    return env


def run_tool(command, env, timeout):
    try:
        done = subprocess.run(command, capture_output=True, env=env, timeout=timeout)
        return done.returncode, done.stdout.decode("utf-8", "replace"), done.stderr.decode("utf-8", "replace"), False
    except subprocess.TimeoutExpired as expired:
        out = (expired.stdout or b"").decode("utf-8", "replace")
        err = (expired.stderr or b"").decode("utf-8", "replace")
        return None, out, err, True


def json_lines(text):
    records = []
    for line in text.splitlines():
        if line.startswith("{"):
            try:
                records.append(json.loads(line))
            except json.JSONDecodeError:
                pass
    return records


def compile_tools(target, tree, mode):
    lib = tree / "build" / mode
    flags = ["-O2"] if mode == "release" else ["-g", *SANITIZE]
    header = (tree / "include" / "mupdf" / "pdf" / "document.h").read_text(encoding="utf-8", errors="replace")
    has_bytes = "pdf_authenticate_password_bytes" in header
    programs = [("render", []), ("password", ["-DHAVE_BYTES"] if has_bytes else []), ("save", [])]
    for program, defines in programs + ([("reader", [])] if has_bytes else []):
        obj = target / f"{program}.o"
        done = subprocess.run(["cc", "-Wall", "-Wextra", "-Werror", *flags, *defines, "-I", str(tree / "include"),
                               "-c", str(HERE / f"{program}.c"), "-o", str(obj)], capture_output=True, text=True)
        if done.returncode or done.stdout or done.stderr:
            fail(f"compiling {program}.c:\n{done.stdout}{done.stderr}")
        done = subprocess.run(["cc", *flags, str(obj), str(lib / "libmupdf.a"), str(lib / "libmupdf-third.a"),
                               "-lm", "-lpthread", "-lstdc++", "-o", str(target / program)],
                              capture_output=True, text=True)
        if done.returncode or done.stdout or done.stderr:
            fail(f"linking {program}:\n{done.stdout}{done.stderr}")
    return has_bytes


def cmd_build(args):
    if args.tools_only:
        target, info = build_info(args.name)
        compile_tools(target, target / "mupdf", info["mode"])
        print(f"{args.name}: tools compiled again")
        return
    if not args.source:
        fail("--source is needed")
    source = Path(args.source).resolve()
    if not (source / "include" / "mupdf" / "fitz.h").is_file():
        fail(f"{source} is not a MuPDF source tree")
    mode = "sanitize" if args.sanitize else "release"
    target = WORK / args.name
    tree = target / "mupdf"
    if target.exists():
        shutil.rmtree(target)
    tree.mkdir(parents=True)

    pack = subprocess.Popen(["tar", "-C", str(source), "--exclude=.git", "-cf", "-", "."], stdout=subprocess.PIPE)
    unpack = subprocess.run(["tar", "-C", str(tree), "-xf", "-"], stdin=pack.stdout)
    pack.stdout.close()
    if pack.wait() or unpack.returncode:
        fail("copying the source failed")

    applied = []
    if args.patches:
        for patch in sorted(Path(args.patches).glob("*.patch")):
            if patch.name[:4] in args.skip:
                continue
            with open(patch, "rb") as data:
                done = subprocess.run(["patch", "-p1", "--no-backup-if-mismatch", "-d", str(tree)],
                                      stdin=data, capture_output=True, text=True)
            if done.returncode:
                fail(f"{patch.name} does not apply:\n{done.stdout}{done.stderr}")
            if re.search(r"offset|fuzz", done.stdout):
                print(f"warning: {patch.name} applies with offset or fuzz:\n{done.stdout}")
            applied.append(patch.name)
    print(f"{args.name}: {len(applied)} patch(es) applied, make ({mode})", flush=True)

    with open(target / "build.log", "w", encoding="utf-8") as log:
        done = subprocess.run(["make", "-C", str(tree), f"-j{args.jobs}", f"build={mode}", *MAKE_FLAGS,
                               "-o", "source/html/css-properties.h", "libs"], stdout=log, stderr=subprocess.STDOUT)
    if done.returncode:
        fail(f"make failed, see {target / 'build.log'}")
    has_bytes = compile_tools(target, tree, mode)

    version_h = (tree / "include" / "mupdf" / "fitz" / "version.h").read_text(encoding="utf-8")
    version = re.search(r'#define FZ_VERSION "([^"]+)"', version_h).group(1)
    info = {"name": args.name, "version": version, "mode": mode, "source": str(source),
            "patches": applied, "password_bytes": has_bytes}
    (target / "info.json").write_text(json.dumps(info, indent=1) + "\n", encoding="utf-8")
    print(f"{args.name}: MuPDF {version}, {mode}, {len(applied)} patch(es), password bytes: {has_bytes}")


def corpus_files(corpus, excludes):
    root = Path(corpus).resolve()
    if not root.is_dir():
        fail(f"{root} is not a folder")
    files = []
    for path in sorted(root.rglob("*")):
        if path.is_file() and path.suffix.lower() == ".pdf":
            rel = path.relative_to(root).as_posix()
            if not any(fnmatch.fnmatch(rel, pattern) for pattern in excludes):
                files.append(rel)
    return root, files


def run_jobs(jobs, work, workers, label):
    results = []
    total = len(jobs)
    start = time.monotonic()
    shown = start
    with concurrent.futures.ThreadPoolExecutor(workers) as pool:
        futures = [pool.submit(work, job) for job in jobs]
        for done, future in enumerate(concurrent.futures.as_completed(futures), 1):
            results.append(future.result())
            now = time.monotonic()
            if done == total or now - shown >= 60:
                shown = now
                print(f"{label}: {done}/{total} jobs, {now - start:.0f} s", flush=True)
    return results


def page_counts(tool, root, files, env, workers, timeout):
    def count(rel):
        code, out, err, timed_out = run_tool([str(tool), "-m", "count", str(root / rel)], env, timeout)
        lines = json_lines(out)
        if timed_out:
            value = "!timeout"
        elif lines and "pages" in lines[0]:
            value = lines[0]["pages"]
        elif lines and "error" in lines[0]:
            value = lines[0]["error"]
        else:
            value = f"!exit {code}"
        return rel, value, err

    counts = {}
    logs = []
    for rel, value, err in run_jobs(files, count, workers, "page count"):
        counts[rel] = value
        if err.strip():
            logs.append((rel, "count", err))
    return counts, logs


def tree_line(tree, file, line, cache):
    path = Path(file) if os.path.isabs(file) else tree / file
    if path not in cache:
        try:
            cache[path] = path.read_text(encoding="utf-8", errors="replace").splitlines()
        except OSError:
            cache[path] = []
    lines = cache[path]
    return lines[line - 1].strip() if 0 < line <= len(lines) else "?"


def sanitizer_summary(logs, tree):
    sites = {}
    errors = []
    cache = {}
    for rel, where, text in logs:
        for raw in text.splitlines():
            line = raw.strip()
            match = UBSAN.match(line)
            if match:
                file = match["file"]
                if file.startswith(str(tree) + "/"):
                    file = file[len(str(tree)) + 1:]
                file = file.removeprefix("./")
                if file.startswith(str(HERE) + "/"):
                    file = "check/" + file[len(str(HERE)) + 1:]
                key = (f"{file}: {tree_line(tree, file, int(match['line']), cache)} | "
                       f"{NUMBER.sub('N', match['message'])}")
                site = sites.setdefault(key, {"files": 0, "first": f"{rel} {where}", "line": int(match["line"])})
                site["files"] += 1
            elif SANITIZER_ERROR.search(line):
                errors.append(f"{rel} {where}: {line}")
    return {"ubsan": sites, "errors": errors}


def corpus_run(args, mode, extra):
    path, info = build_info(args.name)
    tool = path / "render"
    env = environment(info)
    root, files = corpus_files(args.corpus, args.exclude)
    print(f"{args.name}: {len(files)} files, {mode}", flush=True)
    counts, logs = page_counts(tool, root, files, env, args.jobs, args.timeout)

    records = []
    jobs = []
    for rel in files:
        pages = counts[rel]
        if isinstance(pages, str):
            records.append({"file": rel, "page": 0, "error": pages})
            continue
        last = min(pages, args.max_pages) if args.max_pages else pages
        size = (root / rel).stat().st_size
        for first in range(1, last + 1, args.chunk):
            jobs.append((size, rel, first, min(last, first + args.chunk - 1)))
    jobs.sort(key=lambda job: (-job[0], job[1], job[2]))

    def work(job):
        _, rel, first, last = job
        command = [str(tool), "-m", mode, "-p", f"{first}-{last}", *extra, str(root / rel)]
        return (rel, first, last) + run_tool(command, env, args.timeout)

    for rel, first, last, code, out, err, timed_out in run_jobs(jobs, work, args.jobs, mode):
        for record in json_lines(out):
            record["file"] = rel
            record.setdefault("page", 0)
            records.append(record)
        if timed_out or code:
            records.append({"file": rel, "page": -first, "pages": f"{first}-{last}",
                            "crash": "timeout" if timed_out else f"exit {code}"})
        if err.strip():
            logs.append((rel, f"p{first}-{last}", err))

    records.sort(key=lambda record: (record["file"], record["page"], record.get("kind", "")))
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    with open(out, "w", encoding="utf-8") as data:
        for record in records:
            data.write(json.dumps(record, sort_keys=True) + "\n")
    with open(f"{out}.log", "w", encoding="utf-8") as data:
        for rel, where, text in logs:
            data.write(f"=== {rel} {where}\n{text}\n")
    summary = sanitizer_summary(logs, path / "mupdf")
    with open(f"{out}.san.json", "w", encoding="utf-8") as data:
        json.dump(summary, data, indent=1, sort_keys=True)

    errors = sum(1 for record in records if record.get("error"))
    crashes = [record for record in records if record.get("crash")]
    print(f"{args.name}: {len(records)} records, {errors} with an error, {len(crashes)} crashed or timed out jobs, "
          f"{len(summary['ubsan'])} UBSan sites, {len(summary['errors'])} ASan/LSan lines -> {out}")
    for record in crashes:
        print(f"  {record['crash']}: {record['file']} pages {record['pages']}")
    return records, summary


def cmd_render(args):
    corpus_run(args, "render", ["-w", str(args.width), "-z", str(args.zoom), "-t", str(args.tile)])


def cmd_probe(args):
    corpus_run(args, "probe", [])


def load_records(path):
    records = {}
    with open(path, encoding="utf-8") as data:
        for line in data:
            record = json.loads(line)
            records[(record["file"], record["page"], record.get("kind", ""))] = record
    return records


def record_fields(record):
    if record is None:
        return {"missing": True}
    fields = {field: record.get(field) for field in FIELDS}
    for i, tile in enumerate(record.get("tiles") or []):
        fields[f"tile{i + 1}"] = tile
    return fields


def record_changes(a, b):
    if a is None or b is None:
        return ["missing"]
    fields_a, fields_b = record_fields(a), record_fields(b)
    return [field for field in dict.fromkeys([*fields_a, *fields_b]) if fields_a.get(field) != fields_b.get(field)]


def interactions(unpatched, patched):
    runs = [*unpatched, *patched]
    update = patches = 0
    tangled = []
    for key in sorted(set().union(*runs)):
        values = [record_fields(run.get(key)) for run in runs]
        for field in dict.fromkeys(name for fields in values for name in fields):
            unpatched_old, unpatched_new, patched_old, patched_new = (fields.get(field) for fields in values)
            if unpatched_old == unpatched_new == patched_old == patched_new:
                continue
            if unpatched_old == patched_old and unpatched_new == patched_new:
                update += 1
            elif unpatched_old == unpatched_new and patched_old == patched_new:
                patches += 1
            else:
                tangled.append((key, field))
    return update, patches, tangled


def cmd_compare(args):
    saved = []
    loaded = []
    for old, new in args.pair:
        a, b = load_records(old), load_records(new)
        loaded.append((a, b))
        changes = {}
        for key in sorted(set(a) | set(b)):
            kinds = record_changes(a.get(key), b.get(key))
            if kinds:
                changes[key] = kinds
        by_kind = {}
        for kinds in changes.values():
            for kind in kinds:
                by_kind[kind] = by_kind.get(kind, 0) + 1
        print(f"{old} -> {new}: {len(set(a) | set(b))} records, {len(changes)} changed "
              f"({', '.join(f'{kind} {count}' for kind, count in sorted(by_kind.items())) or 'nothing'})")
        for (file, page, _), kinds in list(changes.items())[:args.limit]:
            print(f"  {file} page {page}: {', '.join(kinds)}")
        if len(changes) > args.limit:
            print(f"  ... {len(changes) - args.limit} more")
        saved.append({"old": old, "new": new,
                      "changes": [{"file": f, "page": p, "kinds": k} for (f, p, _), k in changes.items()]})
    if args.save:
        Path(args.save).write_text(json.dumps(saved, indent=1) + "\n", encoding="utf-8")
    if len(loaded) == 2:
        update, patches, tangled = interactions(*loaded)
        print(f"{update} fields changed by the update alone (the same with and without the patches), "
              f"{patches} by the patches alone (the same in both versions), {len(tangled)} where the two interact")
        for (file, page, kind), field in tangled[:args.limit]:
            print(f"  {file} page {page}{f' {kind}' if kind else ''}: {field}")
        if len(tangled) > args.limit:
            print(f"  ... {len(tangled) - args.limit} more")
        if tangled:
            sys.exit(1)


def read_pnm(path):
    data = path.read_bytes()
    match = re.match(rb"P6\s+(\d+)\s+(\d+)\s+255\s", data)
    if not match:
        return None
    return int(match[1]), int(match[2]), data[match.end():]


def write_png(path, width, height, rgb):
    def chunk(tag, body):
        return struct.pack(">I", len(body)) + tag + body + struct.pack(">I", zlib.crc32(tag + body) & 0xffffffff)

    stride = width * 3
    raw = b"".join(b"\0" + rgb[y * stride:(y + 1) * stride] for y in range(height))
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">2I5B", width, height, 8, 2, 0, 0, 0))
                     + chunk(b"IDAT", zlib.compress(raw, 6)) + chunk(b"IEND", b""))


def image_difference(old, new):
    width, height, a = old
    _, _, b = new
    stride = width * 3
    out = bytearray(255 - (255 - value) // 4 for value in a)
    count = worst = 0
    box = [width, height, -1, -1]
    for y in range(height):
        row = slice(y * stride, (y + 1) * stride)
        if a[row] == b[row]:
            continue
        for x in range(width):
            i = y * stride + x * 3
            delta = max(abs(a[i] - b[i]), abs(a[i + 1] - b[i + 1]), abs(a[i + 2] - b[i + 2]))
            if delta:
                count += 1
                worst = max(worst, delta)
                box = [min(box[0], x), min(box[1], y), max(box[2], x), max(box[3], y)]
                out[i:i + 3] = b"\xff\x00\x00"
    return count, worst, box, bytes(out)


def cmd_show(args):
    saved = json.loads(Path(args.changes).read_text(encoding="utf-8"))[args.index]["changes"]
    old_path, _ = build_info(args.old)
    new_path, _ = build_info(args.new)
    root = Path(args.corpus).resolve()
    out = Path(args.out)
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    rows = []
    for number, change in enumerate(saved[:args.limit], 1):
        file, page, kinds = change["file"], change["page"], change["kinds"]
        if page <= 0:
            rows.append((file, page, kinds, ["no page images: " + ", ".join(kinds)]))
            continue
        cells = []
        prefix = f"{number:04d}"
        for name, path in ((args.old, old_path), (args.new, new_path)):
            run_tool([str(path / "render"), "-m", "render", "-p", str(page), "-o", str(out / f"{prefix}-{name}"),
                      str(root / file)], dict(os.environ), args.timeout)
        for kind in kinds:
            if kind == "lines" and "text" in kinds:
                continue
            if kind in ("text", "lines"):
                a = (out / f"{prefix}-{args.old}-p{page}-text.txt")
                b = (out / f"{prefix}-{args.new}-p{page}-text.txt")
                if a.is_file() and b.is_file():
                    diff = list(difflib.unified_diff(a.read_text(errors="replace").splitlines(),
                                                     b.read_text(errors="replace").splitlines(),
                                                     args.old, args.new, lineterm="", n=1))
                    (out / f"{prefix}-text.diff").write_text("\n".join(diff) + "\n", encoding="utf-8")
                    cells.append(f"<b>text</b> ({len(diff)} diff lines, <a href='{prefix}-text.diff'>diff</a>)"
                                 f"<pre>{html.escape(chr(10).join(diff[:24]))}</pre>")
                continue
            image = "full" if kind == "full" else kind
            a = out / f"{prefix}-{args.old}-p{page}-{image}.pnm"
            b = out / f"{prefix}-{args.new}-p{page}-{image}.pnm"
            if not (a.is_file() and b.is_file()):
                cells.append(f"<b>{kind}</b>: no image")
                continue
            old_image, new_image = read_pnm(a), read_pnm(b)
            if not old_image or not new_image or old_image[:2] != new_image[:2]:
                cells.append(f"<b>{kind}</b>: the sizes differ")
                continue
            count, worst, box, picture = image_difference(old_image, new_image)
            width, height = old_image[:2]
            names = []
            for suffix, rgb in (("old", old_image[2]), ("new", new_image[2]), ("diff", picture)):
                png = f"{prefix}-{image}-{suffix}.png"
                write_png(out / png, width, height, rgb)
                names.append(png)
            cells.append(f"<b>{kind}</b>: {count} pixels differ, largest difference {worst}, area {box}<br>"
                         + "".join(f"<a href='{n}'><img src='{n}' width='300'></a> " for n in names))
        for leftover in out.glob(f"{prefix}-*.pnm"):
            leftover.unlink()
        rows.append((file, page, kinds, cells))
    body = "".join(f"<tr><td>{html.escape(file)}<br>page {page}<br>{', '.join(kinds)}</td><td>{'<br>'.join(cells)}</td></tr>"
                   for file, page, kinds, cells in rows)
    (out / "index.html").write_text(
        f"<!DOCTYPE html><meta charset='utf-8'><title>{html.escape(args.old)} vs {html.escape(args.new)}</title>"
        f"<p>Old: {html.escape(args.old)}, new: {html.escape(args.new)}. Each image: old, new, "
        f"difference (red pixels differ).</p><table border='1' cellpadding='4'>{body}</table>\n", encoding="utf-8")
    print(f"{len(rows)} changed pages -> {out / 'index.html'}")


def cmd_abort(args):
    path, info = build_info(args.name)
    tool = path / "render"
    env = environment(info)
    root = Path(args.corpus).resolve()
    pages = {}
    for (file, page, _), record in load_records(args.probe).items():
        if page > 0 and not record.get("error") and any(record.get(feature) for feature in FEATURES):
            pages.setdefault(file, []).append(record)
    selected = []
    for file, records in sorted(pages.items()):
        records.sort(key=lambda record: record["page"])
        chosen = []
        for feature in FEATURES:
            first = next((record["page"] for record in records if record.get(feature)), None)
            if first is not None and first not in chosen:
                chosen.append(first)
        selected += [(file, page) for page in chosen[:args.per_file]]
    print(f"{args.name}: {len(selected)} pages of {len(pages)} files, {args.points} points each", flush=True)

    def work(job):
        file, page = job
        command = [str(tool), "-m", "abort", "-p", str(page), "-n", str(args.points), str(root / file)]
        return (file, page) + run_tool(command, env, args.timeout)

    records = []
    logs = []
    for file, page, code, out, err, timed_out in run_jobs(selected, work, args.jobs, "abort"):
        for record in json_lines(out):
            record["file"] = file
            record.setdefault("page", 0)
            records.append(record)
        if timed_out or code:
            records.append({"file": file, "page": page, "kind": "crash",
                            "crash": "timeout" if timed_out else f"exit {code}"})
        if err.strip():
            logs.append((file, f"p{page}", err))
    records.sort(key=lambda record: (record["file"], record["page"], record.get("kind", "")))
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    with open(out, "w", encoding="utf-8") as data:
        for record in records:
            data.write(json.dumps(record, sort_keys=True) + "\n")
    with open(f"{out}.log", "w", encoding="utf-8") as data:
        for file, where, text in logs:
            data.write(f"=== {file} {where}\n{text}\n")
    summary = sanitizer_summary(logs, path / "mupdf")
    with open(f"{out}.san.json", "w", encoding="utf-8") as data:
        json.dump(summary, data, indent=1, sort_keys=True)

    sweeps = [record for record in records if record.get("kind") in ("full", "tile")]
    points = sum(record["points"] for record in sweeps)
    aborted = sum(record["aborted"] for record in sweeps)
    failed = [record for record in sweeps if record["failed"]]
    mismatched = [record for record in sweeps if record["mismatch"]]
    crashes = [record for record in records if record.get("crash")]
    print(f"{len(sweeps)} sweeps, {points} runs, {aborted} aborted while drawing, "
          f"{sum(r['failed'] for r in failed)} ended with another error, "
          f"{sum(r['mismatch'] for r in mismatched)} redraws differ, {len(crashes)} crashed or timed out, "
          f"largest delay {max((r['worst_ms'] for r in sweeps), default=0):.1f} ms, "
          f"{len(summary['ubsan'])} UBSan sites, {len(summary['errors'])} ASan/LSan lines -> {out}")
    for record in mismatched + failed + crashes:
        print(f"  {record['file']} page {record['page']} {record.get('kind')}: "
              f"{record.get('first_mismatch') or record.get('first_failure') or record.get('crash')}")


def cmd_sites(args):
    old = json.loads(Path(args.old).read_text(encoding="utf-8"))
    new = json.loads(Path(args.new).read_text(encoding="utf-8"))
    for title, keys, source in (("only in the old run", set(old["ubsan"]) - set(new["ubsan"]), old),
                                ("only in the new run", set(new["ubsan"]) - set(old["ubsan"]), new),
                                ("in both", set(old["ubsan"]) & set(new["ubsan"]), new)):
        print(f"{title}: {len(keys)}")
        for key in sorted(keys):
            site = source["ubsan"][key]
            print(f"  {key}  [{site['files']} job(s), first: {site['first']}]")
    for title, source in (("old", old), ("new", new)):
        if source["errors"]:
            print(f"ASan/LSan in the {title} run:")
            for line in source["errors"][:40]:
                print(f"  {line}")


def pdfdoc(raw):
    out = bytearray()
    for character in raw.decode("utf-8", errors="replace"):
        code = ord(character)
        if 0x20 <= code <= 0x7E or (0xA1 <= code <= 0xFF and code != 0xAD):
            out.append(code)
    return bytes(out)


def expected_access(entry, mode, password):
    revision = entry["revision"]
    if revision == 0:
        return 1
    user, owner = bytes.fromhex(entry["user"]), bytes.fromhex(entry["owner"])
    if mode in ("z", "n"):
        password = b""
    elif mode == "t":
        password = password.split(b"\0")[0]
        password = pdfdoc(password) if revision <= 4 else password
    cut = 32 if revision <= 4 else 127
    access = 0
    if password[:cut] == user[:cut]:
        access |= 2
    if password[:cut] == owner[:cut]:
        access |= 4
    if not password and access == 4:
        access = 0
    if mode in ("b", "n") and access == 6:
        access = 2
    return access


def candidates(entry):
    user, owner = bytes.fromhex(entry["user"]), bytes.fromhex(entry["owner"])
    result = [("b", user), ("b", owner), ("b", b"wrong"), ("b", b""), ("b", b"\0"), ("n", b""), ("n", b"abcde"),
              ("z", b""), ("t", b""), ("t", b"wrong"), ("t", owner)]
    if b"\0" not in user:
        result.append(("t", user))
    name = entry["name"]
    cut = 32 if entry["revision"] <= 4 else 127
    if name.endswith("_pdfdoc"):
        text = user.decode("latin-1").encode("utf-8")
        result += [("t", text), ("b", text)]
    if name.endswith("_nul"):
        result += [("b", user[:3]), ("t", user[:3]), ("b", user + b"x"), ("b", owner[1:])]
    if name.endswith("_long"):
        result += [("b", user[:cut]), ("b", user[:cut - 1]), ("b", user[:cut + 1]), ("t", user[:cut]),
                   ("t", user[:cut - 1])]
    if name.endswith("_utf8") or name.endswith("_same"):
        result += [("b", user[:-1]), ("b", user + b" ")]
    return result


def cmd_password(args):
    text_path, text_info = build_info(args.text_build)
    bytes_path, bytes_info = build_info(args.bytes_build)
    if text_info["password_bytes"] or not bytes_info["password_bytes"]:
        fail("the first build must be one without pdf_authenticate_password_bytes, the second one with it")
    entries = json.loads((PASSWORDS / "manifest.json").read_text(encoding="utf-8"))
    failures = checked = 0

    def run(path, info, file, cases):
        command = [str(path / "password"), str(file)]
        for mode, password in cases:
            command += [mode, password.hex() or "-"]
        code, out, err, _ = run_tool(command, environment(info, halt=True), args.timeout)
        return code, out.splitlines(), err

    for entry in entries:
        file = PASSWORDS / f"{entry['name']}.pdf"
        cases = candidates(entry)
        text_code, text_lines, text_err = run(text_path, text_info, file, cases)
        bytes_code, bytes_lines, bytes_err = run(bytes_path, bytes_info, file, cases)
        for label, code, err in ((args.text_build, text_code, text_err), (args.bytes_build, bytes_code, bytes_err)):
            if code != 0 or err.strip():
                failures += 1
                print(f"FAIL {entry['name']} {label}: exit {code}\n{err[-3000:]}")
        if len(text_lines) != len(cases) or len(bytes_lines) != len(cases):
            failures += 1
            print(f"FAIL {entry['name']}: {len(text_lines)}/{len(bytes_lines)} lines for {len(cases)} cases")
            continue
        for (mode, password), text_line, bytes_line in zip(cases, text_lines, bytes_lines):
            checked += 1
            access = int(bytes_line.split(" access=")[1].split(" ")[0])
            text = bytes_line.split(" text=", 1)[1]
            want = expected_access(entry, mode, password)
            problems = []
            if mode in ("t", "z") and text_line != bytes_line:
                problems.append(f"text path differs: [{text_line}] / [{bytes_line}]")
            if access != want:
                problems.append(f"access {access}, expected {want}")
            if access > 0 and text != f"P23 {entry['name']}":
                problems.append(f"page text [{text}]")
            if problems:
                failures += 1
                print(f"FAIL {entry['name']} {mode} {password.hex() or '-'}: " + "; ".join(problems))
            elif args.verbose:
                print(f"ok   {entry['name']:<10} {mode} {password.hex() or '-':<40.40} access={access}")
    print(f"{checked} checks, {failures} failures")
    sys.exit(1 if failures else 0)


def has_patch(info, number):
    return any(name.startswith(f"{number}-") for name in info["patches"])


def drawn(path, info, file, timeout):
    code, out, err, timed_out = run_tool([str(path / "render"), "-m", "render", str(file)],
                                         environment(info, halt=True), timeout)
    pages = [{key: record.get(key) for key in ("page", "error", "full", "tiles", "text", "lines")}
             for record in json_lines(out)]
    if timed_out or code or err.strip():
        return pages, f"drawing {file.name}: exit {'timeout' if timed_out else code}: {err[-2000:]}"
    return pages, None


def cmd_save(args):
    builds = [(name, *build_info(name)) for name in args.builds]
    entries = json.loads((SAVES / "manifest.json").read_text(encoding="utf-8"))
    for fix in sorted({entry["fixed_by"] for entry in entries if entry["fixed_by"]}):
        present = [has_patch(info, fix) for _, _, info in builds]
        if all(present) or not any(present):
            fail(f"give at least one build with {fix} and one without it")
    failures = checked = 0
    for name, path, info in builds:
        out = path / "saved"
        if out.exists():
            shutil.rmtree(out)
        out.mkdir()
        for entry in entries:
            checked += 1
            source = SAVES / f"{entry['name']}.pdf"
            target = out / source.name
            code, text, err, timed_out = run_tool([str(path / "save"), str(source), str(target)],
                                                  environment(info, halt=True), args.timeout)
            result = next(iter(json_lines(text)), {})
            saved = result.get("saved") is True
            lost = result.get("annotations_lost")
            if saved and not isinstance(lost, int):
                fail(f"{name}: save reports no annotation count, compile its tools again (build {name} --tools-only)")
            skipped = (result.get("pages") or 0) - (result.get("grafted") or 0)
            whole = saved and skipped == 0 and lost == 0
            outcome = ("saved" if whole else f"not saved: {result.get('error', '-')}" if not saved
                       else f"saved with {skipped} page(s) skipped and the annotations of {lost} page(s) lost")
            problems = []
            if timed_out or code or err.strip():
                problems.append(f"exit {'timeout' if timed_out else code}: {err[-2000:]}")
            if whole != (entry["fixed_by"] is None or has_patch(info, entry["fixed_by"])):
                problems.append(f"saved whole, expected an error, a skipped page or lost annotations without "
                                f"{entry['fixed_by']}" if whole else outcome)
            if whole:
                before, before_problem = drawn(path, info, source, args.timeout)
                after, after_problem = drawn(path, info, target, args.timeout)
                problems += [problem for problem in (before_problem, after_problem) if problem]
                if not before or before != after:
                    problems.append("the saved copy does not draw like the original")
            if problems:
                failures += 1
                print(f"FAIL {entry['name']} {name}: " + "; ".join(problems))
            elif args.verbose:
                print(f"ok   {entry['name']:<28} {name}: {outcome}")
    print(f"{checked} checks, {failures} failures")
    sys.exit(1 if failures else 0)


def damaged(data, chance):
    out = bytearray(data)
    kind = chance.randrange(4)
    if kind == 0:
        for _ in range(chance.choice((1, 3, 10, 50))):
            out[chance.randrange(len(out))] = chance.randrange(256)
    elif kind == 1:
        start = chance.randrange(len(out))
        del out[start:start + chance.choice((1, 20, 400, 5000))]
    elif kind == 2:
        start = chance.randrange(len(out))
        piece = out[start:start + chance.choice((20, 400, 5000))]
        place = chance.randrange(len(out))
        out[place:place] = piece
    else:
        numbers = [match.span() for match in re.finditer(rb"\d+", bytes(out))]
        for _ in range(chance.choice((1, 4, 12))):
            start, end = chance.choice(numbers) if numbers else (0, 1)
            digits = str(chance.choice((0, 1, 2, 7, 65535, 2147483647, 4294967296, chance.randrange(200)))).encode()
            out[start:end] = digits[:end - start].rjust(end - start, b"0")
    return bytes(out) or b"%"


def cmd_reader(args):
    path, info = build_info(args.name)
    env = environment(info, halt=True)
    root, files = corpus_files(args.corpus, args.exclude)
    passwords = {}
    if args.passwords:
        for line in Path(args.passwords).read_text(encoding="utf-8").splitlines():
            name, _, password = line.partition("\t")
            passwords[name] = password
    small = [rel for rel in files if 0 < (root / rel).stat().st_size <= args.small]
    jobs = [] if args.no_walk else [("walk", rel, 0) for rel in files]
    jobs += [("damage", small[number % len(small)], number) for number in range(args.damage)]
    jobs += [("refuse", rel, 0) for rel in small[::max(1, len(small) // args.refuse)][:args.refuse]] if args.refuse else []
    print(f"{args.name}: {sum(1 for job in jobs if job[0] == 'walk')} files, {args.damage} damaged ones, "
          f"{sum(1 for job in jobs if job[0] == 'refuse')} with every allocation refused", flush=True)

    def work(job):
        kind, rel, number = job
        password = passwords.get(Path(rel).name, "")
        with tempfile.TemporaryDirectory(dir=path) as folder:
            source = root / rel
            if kind == "damage":
                target = Path(folder) / "damaged.pdf"
                target.write_bytes(damaged(source.read_bytes(), random.Random(args.seed + number)))
                source = target
            done = run_tool([str(path / "reader"), "refuse" if kind == "refuse" else "walk", str(source), password], env, args.timeout)
        return (kind, rel, number) + done

    records = []
    failures = []
    for kind, rel, number, code, out, err, timed_out in run_jobs(jobs, work, args.jobs, "reader"):
        lines = json_lines(out)
        records += [dict(line, file=rel, kind=kind, number=number) for line in lines]
        report = "\n".join(line for line in err.splitlines() if UBSAN.match(line) or SANITIZER_ERROR.search(line))
        if timed_out or code or report or not lines or any(line.get("result") == "bad text" for line in lines):
            failures.append(f"{kind} {rel} {number}: {'timeout' if timed_out else f'exit {code}'} {(report or err[-600:])[:600]}")
        others = sum(line.get("inherited", 0) != 0 for line in lines) if kind == "walk" else 0
        if others:
            failures.append(f"walk {rel}: {lines[0]['inherited']} page(s) inherit something else than by their 'Parent'")
    records.sort(key=lambda record: (record["kind"], record["file"], record["number"], record.get("at", 0)))
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    with open(out, "w", encoding="utf-8") as data:
        for record in records:
            data.write(json.dumps(record, sort_keys=True) + "\n")
    for kind in ("walk", "damage"):
        results = {}
        for record in records:
            if record["kind"] == kind:
                results[record["result"]] = results.get(record["result"], 0) + 1
        print(f"{kind}: " + (", ".join(f"{result} {count}" for result, count in sorted(results.items())) or "nothing"))
    print(f"{sum(record.get('refused', 0) for record in records)} runs with a refused allocation, "
          f"{len(failures)} failures -> {out}")
    for failure in failures[:40]:
        print(f"  {failure}")
    sys.exit(1 if failures else 0)


def main():
    parser = argparse.ArgumentParser(description="Desktop checks of the ReePDF MuPDF build.")
    commands = parser.add_subparsers(dest="command", required=True)

    build = commands.add_parser("build", help="copy a MuPDF source tree, apply patches, build it with the phone flags")
    build.add_argument("name")
    build.add_argument("--source", help="MuPDF source tree with its submodules")
    build.add_argument("--tools-only", action="store_true", help="only compile the check programs again")
    build.add_argument("--patches", help="folder of *.patch files, applied in name order")
    build.add_argument("--skip", action="append", default=[], help="number of a patch to leave out, e.g. 0023")
    build.add_argument("--sanitize", action="store_true", help="ASan, UBSan and LSan instead of release")
    build.add_argument("--jobs", type=int, default=os.cpu_count())
    build.set_defaults(run=cmd_build)

    for name, function, text in (("render", cmd_render, "draw every page, two zoomed tiles and the text"),
                                 ("probe", cmd_probe, "list the image, shading and ICC use of every page")):
        command = commands.add_parser(name, help=text)
        command.add_argument("name")
        command.add_argument("corpus")
        command.add_argument("out")
        command.add_argument("--exclude", action="append", default=[], help="glob of corpus paths to skip")
        command.add_argument("--max-pages", type=int, default=0, help="only the first pages of each file")
        command.add_argument("--chunk", type=int, default=50, help="pages per job")
        command.add_argument("--jobs", type=int, default=os.cpu_count())
        command.add_argument("--timeout", type=int, default=3600, help="seconds per job")
        if name == "render":
            command.add_argument("--width", type=int, default=1080)
            command.add_argument("--zoom", type=float, default=3)
            command.add_argument("--tile", type=int, default=512)
        command.set_defaults(run=function)

    compare = commands.add_parser("compare", help="list the pages whose images or text differ; with two pairs "
                                  "(unpatched old and new, patched old and new) fail where the patches and the "
                                  "update interact")
    compare.add_argument("--pair", nargs=2, action="append", required=True, metavar=("OLD", "NEW"))
    compare.add_argument("--save", help="write the changes as JSON")
    compare.add_argument("--limit", type=int, default=50)
    compare.set_defaults(run=cmd_compare)

    show = commands.add_parser("show", help="draw the changed pages with two builds and write an HTML page")
    show.add_argument("old")
    show.add_argument("new")
    show.add_argument("corpus")
    show.add_argument("changes", help="JSON written by compare --save")
    show.add_argument("out")
    show.add_argument("--index", type=int, default=0, help="which pair of the saved comparison")
    show.add_argument("--limit", type=int, default=500)
    show.add_argument("--timeout", type=int, default=600)
    show.set_defaults(run=cmd_show)

    sweep = commands.add_parser("abort", help="abort pages with images, shadings or ICC colors at many points")
    sweep.add_argument("name")
    sweep.add_argument("corpus")
    sweep.add_argument("probe", help="output of the probe command")
    sweep.add_argument("out")
    sweep.add_argument("--points", type=int, default=40)
    sweep.add_argument("--per-file", type=int, default=6)
    sweep.add_argument("--jobs", type=int, default=os.cpu_count())
    sweep.add_argument("--timeout", type=int, default=7200, help="seconds per page")
    sweep.set_defaults(run=cmd_abort)

    sites = commands.add_parser("sites", help="compare the UBSan sites of two runs (*.san.json)")
    sites.add_argument("old")
    sites.add_argument("new")
    sites.set_defaults(run=cmd_sites)

    password = commands.add_parser("password", help="check the password functions on the files in passwords/")
    password.add_argument("text_build", help="build without pdf_authenticate_password_bytes")
    password.add_argument("bytes_build", help="build with pdf_authenticate_password_bytes")
    password.add_argument("--verbose", action="store_true")
    password.add_argument("--timeout", type=int, default=600)
    password.set_defaults(run=cmd_password)

    save = commands.add_parser("save", help="save the files in save/ as the app repairs a file and draw the copies")
    save.add_argument("builds", nargs="+", help="patched builds, with and without each patch that manifest.json names")
    save.add_argument("--verbose", action="store_true")
    save.add_argument("--timeout", type=int, default=600)
    save.set_defaults(run=cmd_save)

    reader = commands.add_parser("reader", help="read every page and object of the corpus with the app's reader, whole and "
                                 "damaged, and with every allocation refused in turn")
    reader.add_argument("name")
    reader.add_argument("corpus")
    reader.add_argument("out")
    reader.add_argument("--exclude", action="append", default=[], help="glob of corpus paths to skip")
    reader.add_argument("--passwords", help="lines of a file name, a tab and its password")
    reader.add_argument("--no-walk", action="store_true", help="only the damaged files and the refused allocations")
    reader.add_argument("--damage", type=int, default=5000, help="number of randomly damaged files")
    reader.add_argument("--refuse", type=int, default=40, help="number of small files read with refused allocations")
    reader.add_argument("--small", type=int, default=200000, help="largest size in bytes of a file to damage or refuse")
    reader.add_argument("--seed", type=int, default=1)
    reader.add_argument("--jobs", type=int, default=os.cpu_count())
    reader.add_argument("--timeout", type=int, default=900, help="seconds per file")
    reader.set_defaults(run=cmd_reader)

    args = parser.parse_args()
    args.run(args)


if __name__ == "__main__":
    main()
