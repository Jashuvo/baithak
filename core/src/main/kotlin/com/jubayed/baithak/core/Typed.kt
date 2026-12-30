package com.jubayed.baithak.core

/**
 * Addresses, paths and commands are said in words: "jump01 dot shop dot net", "slash etc slash hosts", "df dash h". Here
 * they become what is typed, `jump01.shop.net`, `/etc/hosts` and `df -h`, wherever that is plain. A language model
 * that sees them so copies them right; left to work them out itself, it makes some of them up.
 */
object Typed {
    private const val W = "[A-Za-z0-9]+"
    private val ENDS = "com|net|org|io|dev|app|ai|gov|edu|us|uk|bd|in|co|local|internal|lan|log|txt|conf|cfg|ini|sh|bash|py|js|ts|kt|java|repo|yml|yaml|json|xml|html|css|sql|csv|zip|tar|gz|exe|msi|rpm|deb|apk|dmg|iso|mp4|mp3|wav|png|jpg|pdf|xls|xlsx|doc|docx|ppt|pptx|md|bak|key|pem|crt|env"
    private val DOTS = Regex("\\b($W(?:[._-]$W)*)((?: dot $W)+)\\b", RegexOption.IGNORE_CASE)
    private val LAST = Regex(" dot (?:$ENDS)$", RegexOption.IGNORE_CASE)
    private val UNDER = Regex("\\b($W) underscore (?=$W)", RegexOption.IGNORE_CASE)
    private val LONG = Regex("(?<= )dash dash ($W)\\b", RegexOption.IGNORE_CASE)
    private val PATH = Regex("(?<![\\p{L}\\d./] )(?<![\\p{L}\\d])((?:slash [A-Za-z0-9_.-]+[ ]?){2,})|(?<= )((?:slash [A-Za-z0-9_.-]+[ ]?){2,})", RegexOption.IGNORE_CASE)
    private val AFTER = Regex("([a-z0-9]\\.[a-z]{2,}) ?((?:/[A-Za-z0-9_.-]+)+)")
    private val SHORT = Regex("\\b([a-z][\\w.]*) dash ([a-zA-Z]{1,3})\\b(?! dash)")
    private val ONE = Regex("(?<=\\b(?:on|in|to|under|from|at|the|of|cd|ls|for) )slash ($W)\\b", RegexOption.IGNORE_CASE)
    /** A command begins with one of these, or with a word nobody would say otherwise; only then is "dash h" a switch. */
    val COMMAND = Regex("^(?:sudo|su|ls|cd|cp|mv|rm|cat|vi|vim|nano|grep|ps|df|du|top|tail|head|less|find|chmod|chown|mkdir|touch|tar|zip|ssh|scp|sftp|rsync|curl|wget|ping|dig|nslookup|telnet|nc|ip|ifconfig|netstat|ss|systemctl|service|journalctl|mount|umount|yum|dnf|apt|apt-get|apt-cache|apk|zypper|pacman|snap|rpm|dpkg|brew|npm|npx|yarn|pip|python|python3|java|gradle|mvn|make|git|docker|podman|kubectl|helm|terraform|ansible|ansible-playbook|psql|mysql|mongo|redis-cli|openssl|crontab|useradd|usermod|passwd|hostname|uname|echo|export|source|sh|bash|kill|pkill|nohup|screen|tmux|adb|az|aws|gcloud|semanage|restorecon|visudo|ffmpeg|ffprobe|pandoc|magick|node|go|cargo|tee|awk|sed|sort|wc|diff|lsof|free|uptime|date|who|id|env|history|man|dotnet|msbuild|nuget|iisreset|ipconfig|netsh|tracert|choco|winget|pnpm|docker-compose|docker|gitlab-runner|kinit|klist|sqlplus|sqlcmd|lsblk|blkid|fdisk|parted|pvcreate|vgextend|lvextend|resize2fs|xfs_growfs|firewall-cmd|iptables|ufw|hostnamectl|timedatectl|realm|sssctl|nmap|jq|exportfs|showmount|getent|groupadd|visudo|updatedb|locate|traceroute|tcpdump|strace|sysctl|dmesg|reboot|shutdown)$")
    private val IN_COMMAND = Regex("\\b(?:${COMMAND.pattern.substring(4, COMMAND.pattern.length - 2)})\\b(?: [^ .,;?!]+){0,4} $")
    private val JOINED = Regex("\\b([a-z][a-z0-9.]{2,}) dash ([a-z][a-z0-9.]{3,})\\b")
    /** "files dot shop dot net slash docs", "... colon slash srv": what follows an address belongs to it. */
    private val WEB = Regex("\\b(https?) colon slash slash ", RegexOption.IGNORE_CASE)
    private val COLON = Regex("([a-z0-9]\\.[a-z]{2,}) colon (?=slash )", RegexOption.IGNORE_CASE)
    private val BEHIND = Regex("([a-z0-9]\\.[a-z]{2,}:?)((?: slash [A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*)+)")
    /** "upload at files.shop.net:/srv", "ssh nadia at shop.net", "write to nadia at shop.net". */
    private val AT = Regex("\\b([a-z][\\w.-]*) at ((?:[a-z0-9-]+\\.)+[a-z]{2,}(?=:/))|(?<=\\b(?:ssh|sftp) )([a-z][\\w.-]*) at ((?:[a-z0-9-]+\\.)+[a-z]{2,})", RegexOption.IGNORE_CASE)
    private val MAIL = Regex("\\b((?:e-?mail|mail|write|send|address|reach|contact)\\b[^.?!]{0,40}? )([a-z][\\w.-]*) at ((?:[a-z0-9-]+\\.)+(?:com|net|org|io|dev|gov|edu|uk|bd|in|co))\\b", RegexOption.IGNORE_CASE)
    private val SWITCH = Regex("\\bdash ([a-z]{1,8}) colon ([a-z]\\w{0,8})\\b", RegexOption.IGNORE_CASE)
    private val SINGLE = Regex("(?<=[ ,])dash ([a-zA-Z])(?=[ ,.;?!]|$)(?! dash)")
    private val PLAINLY = Regex("\\b(?:ffmpeg|ffprobe|ssh|scp|sftp|rsync|curl|wget|grep|systemctl|journalctl|docker|podman|kubectl|helm|git|chmod|chown|mkdir|nslookup|tar|adb|sudo|python3?|npm|pip)\\b")
    private val SU = Regex("\\bsu dash ([a-z][\\w-]+)")
    private val ANY = Regex("\\b(?:dot|slash|dash|underscore)\\b", RegexOption.IGNORE_CASE)

    fun on(text: String): String {
        if (!ANY.containsMatchIn(text)) return text
        var s = UNDER.replace(text) { it.groupValues[1] + "_" }
        s = DOTS.replace(s) { m -> val tail = m.groupValues[2]; if (Regex(" dot ", RegexOption.IGNORE_CASE).findAll(tail).count() > 1 || LAST.containsMatchIn(tail)) m.groupValues[1] + tail.replace(Regex(" dot ", RegexOption.IGNORE_CASE), ".") else m.value }
        s = LONG.replace(s) { "--" + it.groupValues[1] }; s = SWITCH.replace(s) { "-" + it.groupValues[1] + ":" + it.groupValues[2] }
        s = WEB.replace(s) { it.groupValues[1].lowercase() + "://" }; s = COLON.replace(s) { it.groupValues[1] + ": " }
        s = BEHIND.replace(s) { it.groupValues[1] + it.groupValues[2].replace(" slash ", "/") }
        s = AT.replace(s) { m -> if (m.groupValues[2].isNotEmpty()) m.groupValues[1] + "@" + m.groupValues[2] else m.groupValues[3] + "@" + m.groupValues[4] }
        s = MAIL.replace(s) { m -> m.groupValues[1] + m.groupValues[2] + "@" + m.groupValues[3] }
        s = PATH.replace(s) { m -> val t = m.value; "/" + t.split(Regex("slash ", RegexOption.IGNORE_CASE)).map(String::trim).filter(String::isNotEmpty).joinToString("/") + if (t.endsWith(" ")) " " else "" }
        s = AFTER.replace(s) { it.groupValues[1] + it.groupValues[2] }
        s = ONE.replace(s) { "/" + it.groupValues[1] }.replace("/etc/os release", "/etc/os-release")
        // "su dash oracle" becomes that user with all that is theirs: su - oracle.
        s = SU.replace(s) { "su - " + it.groupValues[1] }
        // "restart mail dash agent" in a command is one name: mail-agent.
        s = JOINED.replace(s) { m -> if (IN_COMMAND.containsMatchIn(s.substring(0, m.range.first))) m.groupValues[1] + "-" + m.groupValues[2] else m.value }
        if (PLAINLY.containsMatchIn(s)) s = SINGLE.replace(s) { "-" + it.groupValues[1] }
        return SHORT.replace(s) { m -> if (COMMAND.matches(m.groupValues[1]) || IN_COMMAND.containsMatchIn(s.substring(0, m.range.first))) m.groupValues[1] + " -" + m.groupValues[2] else m.value }
    }

    /** What in [text] is typed rather than said: an address, a path, a switch, a file, a name with a dash or a line in it. */
    val THING = Regex("(?:https?://)?[\\p{L}\\d_-]+(?:[./@:_-]+[\\p{L}\\d_*$<>-]+)+/?|/[\\p{L}\\d_.-]+(?:/[\\p{L}\\d_.*-]+)*/?|--?[a-z][\\w-]*(?::[a-z]\\w*)?")
}
