#!/usr/bin/env bash
# build_patchsets.sh : rebuild site/patchsets.json from the kitchen, one patch set per model and per
# combination of optional mods (the web flasher's checkboxes pick among them).
#
#   tools/build_patchsets.sh            # kitchen at ../anytone878_kitchen (the fork's `work` branch)
#   KITCHEN=/path/to/kitchen tools/build_patchsets.sh
#
# selfflash is in every set: the page's buttonless updates depend on it. Everything is built on the
# stock band plan (--region 0) with the placeholder radio key; the page drops in each user's own key.
# (KERCHUNK_KEY: the kitchen's env var, named after the project's old name.)
set -euo pipefail

here=$(cd "$(dirname "$0")/.." && pwd)
kitchen=${KITCHEN:-$here/../anytone878_kitchen}
py="$kitchen/.venv/bin/python"
optional=(knobmenu scanstay tnc)        # order matters: it's the build's link order and its name

cd "$kitchen"
for model in uv uvii; do
	"$py" -I patches/mkpatch_debug.py "$model" --region 0 >/dev/null
done

builds=()
for model in uv uvii; do
	stem=$([ "$model" = uvii ] && echo D878UVII || echo D878UV)
	for ((m = 0; m < 1 << ${#optional[@]}; m++)); do
		mods=(selfflash)
		for i in "${!optional[@]}"; do
			((m >> i & 1)) && mods+=("${optional[i]}")
		done
		name="${stem}_V4.00_stock+$(IFS=+; echo "${mods[*]}")"
		echo "== $name"
		KERCHUNK_KEY=placeholder "$py" -I patches/modbuild.py --model "$model" --region 0 "${mods[@]}" |
			grep -E 'emulation|wrote' | sed 's/^/   /'
		builds+=("out/$name")
	done
done

"$py" -I tools/export_patchset.py "$here/site/patchsets.json" "${builds[@]}"
