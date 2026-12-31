#!/system/bin/sh
# Builds the phone's blocked-domain list from whichever lists are switched on.
#
#   /product/etc/dumbify/blocklists/NAME.txt   shipped lists, on when persist.dumbify.block.NAME is 1
#   /data/misc/dumbify/blocked.txt             the owner's own domains to block
#   /data/misc/dumbify/allowed.txt             the owner's exceptions, which always win
#
# The result is /data/misc/dumbify/hosts, which init puts in place of /system/etc/hosts. It is rewritten in place,
# never replaced, so a change takes effect without restarting the phone.
LISTS=${LISTS:-/product/etc/dumbify/blocklists}
OWN=${OWN:-/data/misc/dumbify}
OUT=$OWN/hosts

on=
for f in "$LISTS"/*.txt; do
    name=${f##*/}; name=${name%.txt}
    [ "$(getprop persist.dumbify.block.$name)" = 1 ] && on="$on $f"
done

# Skip the work when nothing changed since last time.
now="$on $(getprop ro.build.version.incremental) $(cat "$OWN/blocked.txt" "$OWN/allowed.txt" 2>/dev/null | cksum)"
[ -s "$OUT" ] && [ "$now" = "$(cat "$OWN/state" 2>/dev/null)" ] && exit 0

for f in "$OWN/blocked.txt" "$OWN/allowed.txt" "$OUT"; do [ -e "$f" ] || : > "$f"; done
{
    printf '127.0.0.1 localhost\n::1 ip6-localhost\n'
    awk '
        { sub(/#.*/, ""); sub(/\r$/, ""); $0 = tolower($0) }
        NF != 1 || $1 !~ /^[a-z0-9_-]+(\.[a-z0-9_-]+)+$/ { next }
        FILENAME == ARGV[1] { allowed[$1]; next }
        !($1 in allowed) && !seen[$1]++ { print "0.0.0.0 " $1 "\n:: " $1 }
    ' "$OWN/allowed.txt" "$OWN/blocked.txt" $on
} > "$OWN/hosts.new" || exit 1
cat "$OWN/hosts.new" > "$OUT" && rm "$OWN/hosts.new" && printf '%s\n' "$now" > "$OWN/state"
