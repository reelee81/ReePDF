#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
root=$(dirname "$here")

version=1.28.7
revision=${MUPDF_REVISION:-reepdf3}
artifact=mupdf-fitz
linux_artifact=mupdf-linux
api=26
abi_list="armeabi-v7a arm64-v8a x86 x86_64"

work=${MUPDF_WORK:-$root/work/mupdf_build}
out=${MUPDF_OUT:-$here/dist}
patches=${MUPDF_PATCHES:-$here/patches}
reader=$here/reader
ndk=${ANDROID_NDK:-$HOME/Android/Sdk/ndk/30.0.16248370}
android_jar=${ANDROID_JAR:-$HOME/Android/Sdk/platforms/android-37.0/android.jar}
gnumake=${GNUMAKE:-/usr/bin/make}

github=https://github.com/ArtifexSoftware
mupdf_commit=7f219ad862f17bb33eb1f4f716a8c03c1b588d9e
submodules=(
    "brotli thirdparty-brotli 05d2263409056fde56805e9cdabd2d31a1f1d427"
    "cmark-gfm thirdparty-cmark-gfm 74e0f5b6b62bbdd1e262c92f4bb2c6c871c6307e"
    "extract extract 8750ac39c30a0d65119b426b5a491c5b8e8bf674"
    "freetype thirdparty-freetype2 0a0221a1347e2f1e07c395263540026e9a0aa7c7"
    "gumbo-parser thirdparty-gumbo-parser 61bd4e736c3b342e592f65be0d65ec6a0acd8dcb"
    "harfbuzz thirdparty-harfbuzz c28ba35a1e6dc4b6b32e2b1d11fd2a408f6c86bb"
    "jbig2dec jbig2dec dc15c39bbbddc90f79c14563d2eb5a794106be8f"
    "lcms2 thirdparty-lcms2 d69c64417c4a33a4629957fc0e08f4f4c5abcc3d"
    "libjpeg thirdparty-libjpeg 627faae398468d5d11e3d694dc325432f734b5c4"
    "mujs mujs 2c61a7bed7e7625c03c6e82e644a711ac4471c1e"
    "openjpeg thirdparty-openjpeg 957029eb875eee1118743f200cb86da9d8289de2"
    "zlib thirdparty-zlib da607da739fa6047df13e66a2af6b8bec7c2a498"
)

src=$work/src
tree=$work/tree
obj=$work/obj
libs=$work/libs
stage=$work/stage
desktop=$work/desktop

usage() {
    echo "usage: $0 [all|fetch|build|desktop|clean]" >&2
    exit 2
}

fetch_repo() {
    local dir=$1 url=$2 commit=$3
    if [ -d "$dir/.git" ] && [ "$(git -C "$dir" rev-parse HEAD 2>/dev/null)" = "$commit" ]; then
        return
    fi
    rm -rf "$dir"
    mkdir -p "$dir"
    git -C "$dir" init -q
    git -C "$dir" fetch -q --depth 1 "$url" "$commit"
    git -C "$dir" checkout -q FETCH_HEAD
    if [ "$(git -C "$dir" rev-parse HEAD)" != "$commit" ]; then
        echo "commit mismatch in $dir" >&2
        exit 1
    fi
}

fetch() {
    echo "fetch: mupdf $mupdf_commit"
    fetch_repo "$src/mupdf" "$github/mupdf.git" "$mupdf_commit"
    local entry path repo commit
    for entry in "${submodules[@]}"; do
        read -r path repo commit <<< "$entry"
        echo "fetch: $path $commit"
        fetch_repo "$src/mupdf/thirdparty/$path" "$github/$repo.git" "$commit"
    done
}

zip_dir() {
    python3 - "$1" "$2" "$3" "$4" <<'EOF'
import os, sys, zipfile
target, base, dirs = sys.argv[1], sys.argv[2], sys.argv[4]
stamp = tuple(int(x) for x in sys.argv[3].split(","))
entries = []
for dirpath, folders, filenames in os.walk(base):
    folders.sort()
    rel = os.path.relpath(dirpath, base).replace(os.sep, "/")
    if rel != "." and (dirs == "all" or rel.split("/")[0] == dirs):
        entries.append((rel + "/", None))
    for name in sorted(filenames):
        path = os.path.join(dirpath, name)
        entries.append((os.path.relpath(path, base).replace(os.sep, "/"), path))
entries.sort(key=lambda e: e[0])
with zipfile.ZipFile(target, "w") as zf:
    for name, path in entries:
        info = zipfile.ZipInfo(name, stamp)
        info.create_system = 0
        if path is None:
            info.external_attr = 0o40755 << 16 | 0x10
            info.compress_type = zipfile.ZIP_STORED
            zf.writestr(info, b"")
        else:
            info.external_attr = 0o100644 << 16
            info.compress_type = zipfile.ZIP_DEFLATED
            with open(path, "rb") as f:
                zf.writestr(info, f.read(), compresslevel=9)
EOF
}

prepare() {
    local target=$1
    rm -rf "$target"
    mkdir -p "$target"

    echo "$2: copy sources"
    tar -C "$src" --exclude=.git -cf - mupdf | tar -C "$target" -xf -

    local patch count=0
    for patch in "$patches"/*.patch; do
        [ -e "$patch" ] || continue
        patch -p1 -s -d "$target/mupdf" --no-backup-if-mismatch < "$patch"
        count=$((count + 1))
    done
    echo "$2: $count patch(es) applied"
    cp -r "$reader" "$target/reader"

    echo "$2: make generate"
    make -s -C "$target/mupdf" -o source/html/css-properties.h generate
}

build() {
    [ -d "$src/mupdf/.git" ] || fetch
    [ -x "$ndk/ndk-build" ] || { echo "missing ndk-build: $ndk" >&2; exit 1; }
    [ -f "$android_jar" ] || { echo "missing android.jar: $android_jar" >&2; exit 1; }
    [ -x "$gnumake" ] || { echo "missing GNU make: $gnumake" >&2; exit 1; }

    rm -rf "$obj" "$libs" "$stage"
    mkdir -p "$stage/aar/jni" "$stage/classes" "$out"
    prepare "$tree" build

    echo "build: ndk-build ($abi_list, android-$api, $("$gnumake" --version | head -n 1))"
    GNUMAKE=$gnumake "$ndk/ndk-build" -j"$(nproc)" \
        NDK_PROJECT_PATH=null \
        APP_BUILD_SCRIPT="$tree/mupdf/platform/java/Android.mk" \
        APP_ABI="$abi_list" \
        APP_PLATFORM="android-$api" \
        APP_OPTIM=release \
        NDK_DEBUG=0 \
        NDK_OUT="$obj" \
        NDK_LIBS_OUT="$libs" \
        ADD_SOURCE_FILES="$tree/reader/reader.c $tree/reader/reader_jni.c" \
        APP_SHORT_COMMANDS=false \
        LOCAL_SHORT_COMMANDS=false

    echo "build: javac"
    find "$tree/mupdf/platform/java/src" "$tree/reader/java" -name '*.java' | sort > "$stage/sources.txt"
    javac --release 8 -Xlint:-options -nowarn -encoding UTF-8 \
        -cp "$android_jar" -d "$stage/classes" @"$stage/sources.txt"
    zip_dir "$stage/aar/classes.jar" "$stage/classes" 1981,1,1,1,1,0 all

    local abi
    for abi in $abi_list; do
        mkdir -p "$stage/aar/jni/$abi"
        cp "$libs/$abi/libmupdf_java.so" "$stage/aar/jni/$abi/"
    done
    : > "$stage/aar/R.txt"
    printf '%s\n%s\n%s\n\n%s\n\n%s' \
        '<?xml version="1.0" encoding="utf-8"?>' \
        '<manifest xmlns:android="http://schemas.android.com/apk/res/android"' \
        '    package="com.artifex.mupdf.fitz" >' \
        "    <uses-sdk android:minSdkVersion=\"$api\" />" \
        '</manifest>' > "$stage/aar/AndroidManifest.xml"
    mkdir -p "$stage/aar/META-INF/com/android/build/gradle"
    cat > "$stage/aar/META-INF/com/android/build/gradle/aar-metadata.properties" <<EOF
aarFormatVersion=1.0
aarMetadataVersion=1.0
minCompileSdk=1
minCompileSdkExtension=0
minAndroidGradlePluginVersion=1.0.0
coreLibraryDesugaringEnabled=false
EOF

    local aar=$out/$artifact-$version-$revision.aar
    zip_dir "$aar" "$stage/aar" 1980,2,1,0,0,0 jni
    echo "build: $aar"
    sha256sum "$aar"

    rm -rf "$tree" "$obj" "$libs" "$stage"
}

build_desktop() {
    [ -d "$src/mupdf/.git" ] || fetch
    [ "$(uname -sm)" = "Linux x86_64" ] || { echo "the desktop library is for Linux on x86_64" >&2; exit 1; }
    local java_home
    java_home=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
    [ -f "$java_home/include/jni.h" ] || { echo "missing jni.h: $java_home/include" >&2; exit 1; }

    prepare "$desktop" desktop
    mkdir -p "$out"

    echo "desktop: make ($(cc --version | head -n 1))"
    local flags="-fPIC -DTOFU_NOTO -DTOFU_CJK -DTOFU_SIL -DAA_BITS=8 -DFZ_ENABLE_BARCODE=0 -ffile-prefix-map=$desktop=."
    make -s -C "$desktop/mupdf" -j"$(nproc)" build=release HAVE_X11=no HAVE_GLUT=no HAVE_CURL=no HAVE_LIBCRYPTO=no \
        "XCFLAGS=$flags" -o source/html/css-properties.h libs > "$desktop/make.log" 2>&1 \
        || { tail -n 20 "$desktop/make.log" >&2; exit 1; }

    local java=$desktop/mupdf/platform/java libs=$desktop/mupdf/build/release source
    for source in "$java/mupdf_native.c" "$desktop/reader/reader.c" "$desktop/reader/reader_jni.c"; do
        cc -O2 -w $flags -DNDEBUG -I "$desktop/mupdf/include" -I "$java_home/include" -I "$java_home/include/linux" \
            -c "$source" -o "$desktop/$(basename "$source" .c).o"
    done
    local library=$out/$linux_artifact-$version-$revision.so
    cc -shared -s -z noexecstack -o "$library" "$desktop/mupdf_native.o" "$desktop/reader.o" "$desktop/reader_jni.o" \
        "$libs/libmupdf.a" "$libs/libmupdf-third.a" -lm -lpthread
    echo "desktop: $library"
    sha256sum "$library"

    rm -rf "$desktop"
}

clean() {
    rm -rf "$work"
}

case "${1:-all}" in
    all) fetch; build; build_desktop ;;
    fetch) fetch ;;
    build) build ;;
    desktop) build_desktop ;;
    clean) clean ;;
    *) usage ;;
esac
