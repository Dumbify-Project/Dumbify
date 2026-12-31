#!/system/bin/sh
# The few things only the system may do, for when Dumbify's app isn't signed as system: that is, when the layer is added to a
# finished LineageOS build instead of being compiled into one. Runs as the shell user, the least Android accepts these from.
#
# The app asks by setting sys.dumbify.do.NAME. Only Dumbify's rules let anyone set those (sepolicy/), only these names exist,
# and only 0 and 1 mean anything. Nothing from the app is ever run as a command.
# Anything that fails is in the log: logcat -s dumbify-do
what=$1; done=

act() {
    case $what:$1 in
        wifi:1)      cmd wifi set-wifi-enabled enabled ;;
        wifi:0)      cmd wifi set-wifi-enabled disabled ;;
        bluetooth:1) cmd bluetooth_manager enable ;;
        bluetooth:0) cmd bluetooth_manager disable ;;
        flight:1)    cmd connectivity airplane-mode enable ;;
        flight:0)    cmd connectivity airplane-mode disable ;;
        overlay:1)   cmd appops set org.dumbify.system SYSTEM_ALERT_WINDOW allow ;;
        assist:1)    # For phones that ran an earlier Dumbify. A new one gets this from the framework overlay.
            cmd notification allow_assistant org.dumbify.launcher/org.dumbify.launcher.Assistant ;;
        rights:1)    # Once, when the phone is new. After that these are the owner's to take away in Settings.
            cmd appops set org.dumbify.files MANAGE_EXTERNAL_STORAGE allow      # Files shows files
            cmd appops set org.dumbify.launcher WRITE_SETTINGS allow ;;         # the brightness slider in Controls
        home:1)      cmd role add-role-holder android.app.role.HOME org.dumbify.launcher && setprop sys.dumbify.did.home 1 ;;
        lists:*)     # The owner's own blocked and allowed sites. Saved as settings by the app, copied here for the next start.
            for l in blocked allowed; do
                s=$(cmd settings get secure "dumbify_$l") || return 1
                [ "$s" = null ] && s=
                rm -f "/data/misc/dumbify/$l.txt"
                printf '%s\n' "$s" | tr ',' '\n' > "/data/misc/dumbify/$l.txt"
                chmod 644 "/data/misc/dumbify/$l.txt"          # the list is made by the system user
            done
            setprop sys.dumbify.hosts changed ;;
    esac </dev/null
}

while v=$(getprop "sys.dumbify.do.$what"); [ "$v" != "$done" ]; do      # look again: it may have changed while this ran
    said=$(act "$v" 2>&1) || log -p w -t dumbify-do "$what $v: $said"
    done=$v
done
