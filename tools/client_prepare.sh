#!/bin/sh
# client_prepare.sh - builds mirror/ for mc4129 from public sources:
#   * official versions     - piston-meta.mojang.com
#   * found (lost) versions - meta.celestia.sh / vault.omniarchive.uk
#   * a1.1.1                - original from vault + gamma byte-patch (same as in the release)
# Run on a modern computer (macOS/Linux); copy the result to Lion afterwards:
#   sh tools/client_prepare.sh
# Environment variables:
#   OUT=mc4129.app/Contents/Resources/mirror   (default ./mirror)
#   ONLY="b1.7.3 inf-20100320"                 (only these versions)
#   SKIP_ASSETS=1                              (do not download 1.6+ assets)
# Requires: curl, awk, sed, grep, perl, unzip, zip, shasum or sha1sum,
# plus coreutils (tr, sort, mktemp, ...). Linux (Debian/Ubuntu):
#   sudo apt-get install -y curl gawk perl unzip zip
# Windows: run inside Git Bash (Git for Windows); cmd.exe/PowerShell won't work.
# Output: dl/versions/<id>/{json,jar}, lib/<maven path>, res/indexes/, res/<xx>/<hash>.
# news-header.png, blog-assets/ and startpage.txt live in the repository and
# are copied into mirror manually (server glue, not game data).
set -eu

# --- required commands (fail early with a clear list) ---
_missing=""
for _cmd in curl awk sed grep perl unzip zip tr sort mktemp; do
    command -v "$_cmd" >/dev/null 2>&1 || _missing="$_missing $_cmd"
done
command -v sha1sum >/dev/null 2>&1 || command -v shasum >/dev/null 2>&1 || _missing="$_missing sha1sum-or-shasum"
if [ -n "$_missing" ]; then
    echo "ERROR: missing required command(s):$_missing" >&2
    echo "Linux (Debian/Ubuntu): sudo apt-get install -y curl gawk perl unzip zip" >&2
    echo "Windows: run this script inside Git Bash (Git for Windows), or use WSL2 Ubuntu." >&2
    exit 1
fi

OUT=${OUT:-mirror}
ONLY=${ONLY:-}
SKIP_ASSETS=${SKIP_ASSETS:-0}
UA="Mozilla/5.0 (Macintosh; Intel Mac OS X 10_7_5) AppleWebKit/605.1.15 (KHTML, like Gecko) Chrome/120.0 Safari/605.1.15"
LOCAL="http://127.0.0.1:8765"
PRE16_ID="pre-1.6"
PRE16_SHA="3d8e55480977e32acd9844e545177e69a52f594b"
PRE16_URL="https://launchermeta.mojang.com/v1/packages/${PRE16_SHA}/pre-1.6.json"

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' 0
mkdir -p "$OUT/dl/versions" "$OUT/lib" "$OUT/res/indexes"
: > "$TMP/libs.list"
: > "$TMP/indexes.list"

sha1_of() {
    if command -v sha1sum >/dev/null 2>&1; then sha1sum "$1" | awk '{print $1}';
    else shasum -a 1 "$1" | awk '{print $1}'; fi
}

fetch() { # url dest [sha1]
    _dest_tmp="$2.tmp"
    curl -fsSL --retry 3 -A "$UA" -o "$_dest_tmp" "$1"
    mv "$_dest_tmp" "$2"
    if [ -n "${3:-}" ]; then
        _actual=$(sha1_of "$2")
        if [ "$_actual" != "$3" ]; then
            echo "SHA1 mismatch: $2 (want $3 got $_actual)" >&2; exit 1
        fi
    fi
}

norm() { tr '\n,' '\n\n' < "$1" > "$2"; }

# --- targeted field extraction from normalized JSON (one field per line) ---
field_after() { # file marker field
    awk -v m="$2" -v f="\"$3\"" '
        {
            if (!seen) {
                pos = index($0, m)
                if (!pos) next
                seen = 1
                rest = substr($0, pos + length(m))
            } else {
                rest = $0
            }
            if (index(rest, f)) { print rest; exit }
        }' "$1" | sed 's/.*"'"$3"'": *"//; s/".*//; s/[^A-Za-z0-9._:\/-]//g'
}
field_after_num() { # file marker field
    awk -v m="$2" -v f="\"$3\"" '
        {
            if (!seen) {
                pos = index($0, m)
                if (!pos) next
                seen = 1
                rest = substr($0, pos + length(m))
            } else {
                rest = $0
            }
            if (index(rest, f)) { print rest; exit }
        }' "$1" | sed 's/.*: *//; s/[^0-9].*//'
}

harvest_libs() { # normalized json -> append "path sha1 url" lines to libs.list
    awk '
        /"path":/  { if (match($0, /"path": *"[^"]*"/))  { p=substr($0,RSTART,RLENGTH); sub(/.*"path": *"/,"",p);  sub(/"$/,"",p) } }
        /"sha1":/  { if (match($0, /"sha1": *"[^"]*"/))  { s=substr($0,RSTART,RLENGTH); sub(/.*"sha1": *"/,"",s);  sub(/"$/,"",s) } }
        /"url":/   { if (match($0, /"url": *"[^"]*"/))   { u=substr($0,RSTART,RLENGTH); sub(/.*"url": *"/,"",u);   sub(/"$/,"",u);
                       if (p != "" && s != "") { print p" "s" "u; p=s=u="" } } }
    ' "$1" >> "$TMP/libs.list"
}

mkdir -p "$TMP"

# --- version list: id + type (same as in the release mirror) ---
VERSIONS="
1.0 release
1.1 release
1.2.1 release
1.2.2 release
1.2.3 release
1.2.4 release
1.2.5 release
1.3.1 release
1.3.2 release
1.4.2 release
1.4.4 release
1.4.5 release
1.4.6 release
1.4.7 release
1.5.1 release
1.5.2 release
1.6.1 release
1.6.2 release
1.6.4 release
1.7.10 release
1.7.2 release
1.7.3 release
1.7.4 release
1.7.5 release
1.7.6 release
1.7.7 release
1.7.8 release
1.7.9 release
2.0-blue snapshot
2.0-preview snapshot
2.0-purple snapshot
2.0-red snapshot
a1.0.10 old_alpha
a1.0.11 old_alpha
a1.0.12 old_alpha
a1.0.13 old_alpha
a1.0.13_01-1038 old_alpha
a1.0.13_01-1444 old_alpha
a1.0.14-1603 old_alpha
a1.0.14-1659 old_alpha
a1.0.14 old_alpha
a1.0.15 old_alpha
a1.0.16 old_alpha
a1.0.16_01 old_alpha
a1.0.16_02 old_alpha
a1.0.17_02 old_alpha
a1.0.17_03 old_alpha
a1.0.17_04 old_alpha
a1.0.1_01 old_alpha
a1.0.2_01 old_alpha
a1.0.2_02 old_alpha
a1.0.3 old_alpha
a1.0.4 old_alpha
a1.0.5-2149 old_alpha
a1.0.5_01 old_alpha
a1.0.6 old_alpha
a1.0.6_01 old_alpha
a1.0.6_03 old_alpha
a1.0.7 old_alpha
a1.0.8_01 old_alpha
a1.0.9 old_alpha
a1.1.0-101847 old_alpha
a1.1.0-131933 old_alpha
a1.1.0 old_alpha
a1.1.1 old_alpha
a1.1.2 old_alpha
a1.1.2_01 old_alpha
a1.2.0-2057 old_alpha
a1.2.0 old_alpha
a1.2.0_01 old_alpha
a1.2.0_02 old_alpha
a1.2.1 old_alpha
a1.2.1_01 old_alpha
a1.2.2a old_alpha
a1.2.2b old_alpha
a1.2.3 old_alpha
a1.2.3_01-0956 old_alpha
a1.2.3_01 old_alpha
a1.2.3_02 old_alpha
a1.2.3_04 old_alpha
a1.2.3_05 old_alpha
a1.2.4_01 old_alpha
a1.2.5 old_alpha
a1.2.6 old_alpha
b1.0.2 old_beta
b1.0 old_beta
b1.0_01 old_beta
b1.1-1245 old_beta
b1.1-1255 old_beta
b1.1_01 old_beta
b1.1_02 old_beta
b1.2 old_beta
b1.2_01 old_beta
b1.2_02-dev old_beta
b1.2_02 old_beta
b1.3-1713 old_beta
b1.3-1733 old_beta
b1.3_01-demo old_beta
b1.3_01 old_beta
b1.3b old_beta
b1.4-1507 old_beta
b1.4 old_beta
b1.4_01 old_beta
b1.5 old_beta
b1.5_01 old_beta
b1.6-tb3 old_beta
b1.6.1 old_beta
b1.6.2 old_beta
b1.6.3 old_beta
b1.6.4 old_beta
b1.6.5 old_beta
b1.6.6 old_beta
b1.6 old_beta
b1.7.2 old_beta
b1.7.3 old_beta
b1.7 old_beta
b1.7_01 old_beta
b1.8-pre1-081459 old_beta
b1.8-pre1-091358 old_beta
b1.8-pre2-121559 old_beta
b1.8-pre2-131225 old_beta
b1.8.1 old_beta
b1.8 old_beta
b1.9-pre1 old_beta
b1.9-pre2 old_beta
b1.9-pre3-1350 old_beta
b1.9-pre3-1402 old_beta
b1.9-pre4-1415 old_beta
b1.9-pre4-1435 old_beta
b1.9-pre5 old_beta
b1.9-pre6 old_beta
c0.0.11a old_alpha
c0.0.12a_03-200018 old_alpha
c0.0.13a old_alpha
c0.0.13a_03 old_alpha
c0.0.14a_08 old_alpha
c0.0.15a-05311904 old_alpha
c0.0.16a_02-081047 old_alpha
c0.0.17a-2014 old_alpha
c0.0.18a_02 old_alpha
c0.0.19a_04 old_alpha
c0.0.19a_06-0137 old_alpha
c0.0.20a_01 old_alpha
c0.0.20a_02 old_alpha
c0.0.21a-2008 old_alpha
c0.0.21a_01 old_alpha
c0.0.22a_05 old_alpha
c0.0.23a_01 old_alpha
c0.24_st_03 old_alpha
c0.25_05_st old_alpha
c0.27_st old_alpha
c0.28_01 old_alpha
c0.29 old_alpha
c0.29_01 old_alpha
c0.29_02 old_alpha
c0.30-c-1900 old_alpha
c0.30-s-1858 old_alpha
c0.30_01c old_alpha
in-20091223-1459 old_alpha
in-20091231-2255 old_alpha
in-20100104-2258 old_alpha
in-20100110 old_alpha
in-20100124-2310 old_alpha
in-20100125 old_alpha
in-20100128-2304 old_alpha
in-20100129-1452 old_alpha
in-20100130 old_alpha
in-20100131-2244 old_alpha
in-20100201-0025 old_alpha
in-20100201-2227 old_alpha
in-20100202-2330 old_alpha
in-20100206-2103 old_alpha
in-20100207-1101 old_alpha
in-20100207-1703 old_alpha
in-20100212-1210 old_alpha
in-20100212-1622 old_alpha
in-20100213 old_alpha
in-20100214 old_alpha
in-20100218-0016 old_alpha
in-20100219 old_alpha
in-20100223 old_alpha
inf-20100227-1433 old_alpha
inf-20100313 old_alpha
inf-20100316 old_alpha
inf-20100320 old_alpha
inf-20100321-1817 old_alpha
inf-20100325-1640 old_alpha
inf-20100327 old_alpha
inf-20100330-1611 old_alpha
inf-20100413-1953 old_alpha
inf-20100414 old_alpha
inf-20100415 old_alpha
inf-20100420 old_alpha
inf-20100607 old_alpha
inf-20100608 old_alpha
inf-20100611 old_alpha
inf-20100615 old_alpha
inf-20100616-1808 old_alpha
inf-20100617-1205 old_alpha
inf-20100617-1531 old_alpha
inf-20100618 old_alpha
inf-20100624 old_alpha
inf-20100625-0922 old_alpha
inf-20100625-1917 old_alpha
inf-20100627 old_alpha
inf-20100629 old_alpha
inf-20100630-1340 old_alpha
inf-20100630-1835 old_alpha
rd-132211 old_alpha
rd-132328 old_alpha
rd-160052 old_alpha
rd-161348 old_alpha
rd-20090515 old_alpha
"

want() {
    [ -z "$ONLY" ] && return 0
    case " $ONLY " in *" $1 "*) return 0 ;; *) return 1 ;; esac
}

# --- welcome ---
[ -t 1 ] && clear 2>/dev/null || true
echo "This script will prepare the mirror folder with 213 game versions from the Mojang and Celestia manifests."
sleep 2
echo ""
echo ""

# --- piston manifest: id -> version url ---
echo "[ FETCHING PISTON MANIFEST ]"
fetch "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json" "$TMP/piston.json"
tr -d '\n' < "$TMP/piston.json" | sed 's/}, */}\n{/g' > "$TMP/piston-lines.txt"
piston_url() {
    grep -F "\"$1\"" "$TMP/piston-lines.txt" | grep '"url"' | head -n 1 | sed -n 's/.*"url": *"\([^"]*\)".*/\1/p'
}

template_json() { # representative id -> cached file path
    _f="$TMP/tpl-$1.json"
    if [ ! -f "$_f" ]; then
        _u=$(piston_url "$1")
        [ -n "$_u" ] || { echo "template $1 not in piston manifest" >&2; exit 1; }
        fetch "$_u" "$_f"
    fi
    echo "$_f"
}

# --- celestia json -> release-style json (template clone) ---
make_clone() { # template_file template_id out id type client_sha client_size
    TPLID="$2" ID="$4" TYPE="$5" SHA="$6" SIZE="$7" LOCAL="$LOCAL" PRE16SHA="$PRE16_SHA" \
    perl -0777 -pe '
        s/"id":\s*"$ENV{TPLID}"/"id": "$ENV{ID}"/;
        s/"type":\s*"[^"]*"/"type": "$ENV{TYPE}"/;
        s#"client":\s*\{[^}]*\}#"client": {"sha1": "$ENV{SHA}", "size": $ENV{SIZE}, "url": "$ENV{LOCAL}/dl/versions/$ENV{ID}/$ENV{ID}.jar"}#;
        s#"assetIndex":\s*\{[^}]*\}#"assetIndex": {"id": "pre-1.6", "sha1": "$ENV{PRE16SHA}", "size": 74091, "totalSize": 49505710, "url": "$ENV{LOCAL}/res/indexes/pre-1.6.json"}#;
    ' "$1" > "$3"
}

patch_a111() { # jar path - grey-screen patch (same byte replacement as in the release)
    _dir="$TMP/a111"
    rm -rf "$_dir"; mkdir -p "$_dir"
    unzip -qq -o "$1" -d "$_dir"
    _cls="$_dir/net/minecraft/client/Minecraft.class"
    _n=$(perl -0777 -ne 'print scalar(() = /\x0c\x0b\x0b\xb8\x02\x03\xa7\x00\x08/g)' "$_cls")
    [ "$_n" = "1" ] || { echo "a1.1.1 gamma pattern not found once (got $_n)" >&2; exit 1; }
    perl -0777 -pi -e 's/\x0c\x0b\x0b\xb8\x02\x03\xa7\x00\x08/\x0c\x0b\x0b\x57\x57\x57\xa7\x00\x08/' "$_cls"
    find "$_dir/META-INF" -maxdepth 1 -type f \( -name '*.SF' -o -name '*.RSA' -o -name '*.DSA' -o -name 'SIG-*' \) -delete 2>/dev/null || true
    ( cd "$_dir" && zip -qr "$TMP/a111.jar" . )
    mv "$TMP/a111.jar" "$1"
}

for_ver() { # id type
    _id=$1; _type=$2
    _vdir="$OUT/dl/versions/$_id"
    mkdir -p "$_vdir"
    _url=$(piston_url "$_id")
    if [ -n "$_url" ]; then
        echo "== $_id (piston)"
        fetch "$_url" "$TMP/v.json"
        norm "$TMP/v.json" "$TMP/vnorm"
        harvest_libs "$TMP/vnorm"
        _asha=$(field_after "$TMP/vnorm" '"assetIndex"' sha1)
        _aurl=$(field_after "$TMP/vnorm" '"assetIndex"' url)
        _aid=$(field_after "$TMP/vnorm" '"assetIndex"' id)
        _csha=$(field_after "$TMP/vnorm" '"client":' sha1)
        _curl=$(field_after "$TMP/vnorm" '"client":' url)
        # json: keep piston "type" as-is (for every piston version it already
        # matches the list; rewriting the first "type" in the file would hit
        # logging.client.type in alphabetical JSONs, e.g. 1.7.10)
        cp "$TMP/v.json" "$TMP/v2.json"
        if [ -n "$_aurl" ]; then
            sed "s|$_aurl|$LOCAL/res/indexes/$_aid.json|g" "$TMP/v2.json" > "$TMP/v3.json"
            mv "$TMP/v3.json" "$TMP/v2.json"
            echo "$_aid $_aurl $_asha" >> "$TMP/indexes.list"
        fi
        mv "$TMP/v2.json" "$_vdir/$_id.json"
        fetch "$_curl" "$_vdir/$_id.jar" "$_csha"
    else
        echo "== $_id (celestia)"
        fetch "https://meta.celestia.sh/versions/v1/$_id.json" "$TMP/c.json"
        norm "$TMP/c.json" "$TMP/cnorm"
        _csha=$(field_after "$TMP/cnorm" '"client":' sha1)
        _csize=$(field_after_num "$TMP/cnorm" '"client":' size)
        _curl=$(field_after "$TMP/cnorm" '"client":' url)
        case "$_id" in
            c0.*)   _tpl=c0.30_01c ;;
            in-*)   _tpl=inf-20100618 ;;
            inf-*)  _tpl=inf-20100618 ;;
            a*)     _tpl=a1.2.6 ;;
            b*)     _tpl=b1.7.3 ;;
            rd-*)   _tpl=rd-132328 ;;
            *)      _tpl=b1.7.3 ;;
        esac
        fetch "$_curl" "$_vdir/$_id.jar"
        _actual=$(sha1_of "$_vdir/$_id.jar")
        if [ "$_actual" != "$_csha" ]; then
            echo "  warn: celestia sha1 differs for $_id (listed $_csha, got $_actual) - using real file"
            _csha=$_actual
        fi
        _csha_final=$_csha; _csize_final=$_csize
        if [ "$_id" = "a1.1.1" ]; then
            patch_a111 "$_vdir/$_id.jar"
            _csha_final=$(sha1_of "$_vdir/$_id.jar")
            _csize_final=$(wc -c < "$_vdir/$_id.jar" | tr -d ' ')
        fi
        _tplfile=$(template_json "$_tpl")
        norm "$_tplfile" "$TMP/tnorm"
        harvest_libs "$TMP/tnorm"
        make_clone "$_tplfile" "$_tpl" "$_vdir/$_id.json" "$_id" "$_type" "$_csha_final" "$_csize_final"
        case "$_id" in
            in-*)
                _f="$_vdir/$_id.json"
                sed 's/AlphaVanillaTweaker/IndevVanillaTweaker/g' "$_f" > "$_f.tmp" && mv "$_f.tmp" "$_f"
                ;;
        esac
        echo "$PRE16_ID $PRE16_URL $PRE16_SHA" >> "$TMP/indexes.list"
    fi
}

echo "$VERSIONS" | while read -r _line; do
    [ -n "$_line" ] || continue
    set -- $_line
    want "$1" || continue
    for_ver "$1" "$2"
done

# --- versions.json manifest (the launcher fetches this list from the mirror;
# without it, it only sees versions already installed locally) ---
echo "[ WRITING VERSIONS MANIFEST ]"
fetch "https://meta.celestia.sh/v1/manifest.json" "$TMP/celestia.json"
VERSIONS_ENV="$VERSIONS" OUT_ENV="$OUT" PISTON_ENV="$TMP/piston.json" CELESTIA_ENV="$TMP/celestia.json" perl -e '
use JSON::PP;
sub load { my $f = shift; open my $fh, "<", $f or die "$f: $!"; local $/; my $t = <$fh>; close $fh; return JSON::PP->new->decode($t); }
my $piston = load($ENV{PISTON_ENV});
my $celestia = load($ENV{CELESTIA_ENV});
my %pt = map { $_->{id} => $_ } @{$piston->{versions}};
my %ct = map { $_->{id} => $_ } @{$celestia->{versions}};
my @entries;
for my $line (split /\n/, $ENV{VERSIONS_ENV}) {
    next unless $line =~ /(\S+)\s+(\S+)/;
    my ($id, $type) = ($1, $2);
    next unless -f "$ENV{OUT_ENV}/dl/versions/$id/$id.json";
    my ($time, $rtime);
    if ($pt{$id}) { $time = $pt{$id}{time}; $rtime = $pt{$id}{releaseTime}; }
    elsif ($ct{$id}) { $rtime = $ct{$id}{releaseTime}; $time = $rtime; }
    else { $time = $rtime = "2010-01-01T00:00:00+00:00"; }
    push @entries, { id => $id, type => $type, time => $time, releaseTime => $rtime };
}
@entries = sort { $b->{releaseTime} cmp $a->{releaseTime} || $b->{time} cmp $a->{time} } @entries;
my ($latest_rel, $latest_snap);
for my $e (@entries) {
    $latest_rel = $e->{id} if !defined $latest_rel && $e->{type} eq "release";
    $latest_snap = $e->{id} if !defined $latest_snap && $e->{type} eq "snapshot";
}
$latest_snap = $latest_rel unless defined $latest_snap;
my $out = { latest => { release => $latest_rel, snapshot => $latest_snap }, versions => \@entries };
open my $ofh, ">", "$ENV{OUT_ENV}/dl/versions/versions.json" or die "$!";
print $ofh JSON::PP->new->encode($out);
close $ofh;
print "  versions.json: ", scalar(@entries), " versions\n";
'

# --- libraries (deduplicated by path) ---
echo "[ FETCHING LIBRARIES ]"
sort -u "$TMP/libs.list" > "$TMP/libs-sorted.list"
while read -r _path _sha _url; do
    [ -n "$_path" ] || continue
    _dest="$OUT/lib/$_path"
    [ -f "$_dest" ] && continue
    mkdir -p "$(dirname "$_dest")"
    echo "  lib $_path"
    fetch "$_url" "$_dest" "$_sha"
done < "$TMP/libs-sorted.list"

# --- assets: indexes + objects ---
if [ "$SKIP_ASSETS" != "1" ]; then
    echo "$PRE16_ID $PRE16_URL $PRE16_SHA" >> "$TMP/indexes.list"
    echo "[ FETCHING ASSET INDEXES + OBJECTS ]"
    sort -u "$TMP/indexes.list" | awk '!seen[$1]++' > "$TMP/indexes-sorted.list"
    while read -r _aid _aurl _asha; do
        [ -n "$_aid" ] || continue
        [ "$_aid" = "$PRE16_ID" ] && _aurl="$PRE16_URL"
        _idx="$OUT/res/indexes/$_aid.json"
        fetch "$_aurl" "$_idx" "$_asha"
        tr '\n,' '\n\n' < "$_idx" | sed -n 's/.*"hash": *"\([0-9a-f]*\)".*/\1/p' | sort -u > "$TMP/hashes.list"
        while read -r _h; do
            [ -n "$_h" ] || continue
            _pre=$(printf %s "$_h" | cut -c1-2)
            _dest="$OUT/res/$_pre/$_h"
            [ -f "$_dest" ] && continue
            mkdir -p "$OUT/res/$_pre"
            fetch "https://resources.download.minecraft.net/$_pre/$_h" "$_dest" "$_h"
        done < "$TMP/hashes.list"
    done < "$TMP/indexes-sorted.list"
    # the old launcher fetches asset indexes from <download base>/indexes/<assets>.json
    # (= /dl/indexes/... on the mirror), not from the assetIndex.url in the JSON
    mkdir -p "$OUT/dl/indexes"
    cp "$OUT"/res/indexes/*.json "$OUT/dl/indexes/"
fi

echo "[ DONE ] mirror in $OUT"
case "$OUT" in
    *mc4129.app/Contents/Resources/mirror*) ;;
    *) echo "  Hint: this folder may be in your home folder or in the project folder; then copy dl/, lib/ and res/ into mc4129.app/Contents/Resources/mirror/ (keep news-header.png, blog-assets/ and startpage.txt there)." ;;
esac
