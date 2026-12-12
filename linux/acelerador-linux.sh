#!/usr/bin/env bash
# =============================================================================
#  ⚡ Acelerador Linux — otimização real para qualquer distribuição
#
#  Uso:   sudo bash acelerador-linux.sh            (menu)
#         sudo bash acelerador-linux.sh --tudo     (aplica tudo, perguntando)
#         sudo bash acelerador-linux.sh --tudo -y  (aplica tudo sem perguntar)
#         sudo bash acelerador-linux.sh --diagnostico
#         sudo bash acelerador-linux.sh --limpar
#         sudo bash acelerador-linux.sh --desfazer
#         ... --simular   mostra o que seria feito, sem mudar nada
#
#  Tudo que é instalado fica em arquivos com "acelerador" no nome e é
#  removido por --desfazer. Nada de arquivos pessoais é apagado.
# =============================================================================
set -u

VERSION="1.0"
CONF=/etc/acelerador.conf
STATE_DIR=/var/lib/acelerador
SYSCTL_FILE=/etc/sysctl.d/99-acelerador.conf
UDEV_FILE=/etc/udev/rules.d/60-acelerador-ioscheduler.rules
BOOT_BIN=/usr/local/sbin/acelerador-boot
UNIT_FILE=/etc/systemd/system/acelerador.service

YES=0; DRY=0; ACTION=""
exec 3>&1   # saída original, para as mensagens de simulação não sumirem em redirecionamentos

# ------------------------------------------------------------------ visual
if [ -t 1 ]; then
    G=$'\e[1;32m'; Y=$'\e[1;33m'; R=$'\e[1;31m'; C=$'\e[1;36m'; B=$'\e[1m'; D=$'\e[2m'; N=$'\e[0m'
else
    G=""; Y=""; R=""; C=""; B=""; D=""; N=""
fi
title() { printf '\n%s━━ %s %s\n' "$C" "$1" "$N"; }
ok()    { printf '  %s✔%s %s\n' "$G" "$N" "$1"; }
warn()  { printf '  %s!%s %s\n' "$Y" "$N" "$1"; }
bad()   { printf '  %s✖%s %s\n' "$R" "$N" "$1"; }
info()  { printf '  %s•%s %s\n' "$D" "$N" "$1"; }
have()  { command -v "$1" >/dev/null 2>&1; }

# Lê do terminal mesmo quando o script vem por pipe (curl | sudo bash).
tty_read() { local v=""; if [ -r /dev/tty ]; then read -r v </dev/tty || true; fi; printf '%s' "$v"; }

ask() {     # pergunta com padrão SIM
    [ "$YES" = 1 ] && return 0
    printf '  %s?%s %s [S/n] ' "$C" "$N" "$1"; local r; r=$(tty_read)
    case "$r" in ""|s|S|y|Y|sim|Sim) return 0;; *) return 1;; esac
}
ask_no() {  # pergunta com padrão NÃO (para mudanças com contrapartida)
    [ "$YES" = 1 ] && return 1
    printf '  %s?%s %s [s/N] ' "$C" "$N" "$1"; local r; r=$(tty_read)
    case "$r" in s|S|y|Y|sim|Sim) return 0;; *) return 1;; esac
}

run() {     # executa (ou só mostra, em --simular)
    if [ "$DRY" = 1 ]; then printf '    %s[simulação]%s %s\n' "$D" "$N" "$*" >&3; return 0; fi
    "$@"
}
write_file() {  # write_file caminho  (conteúdo pelo stdin)
    if [ "$DRY" = 1 ]; then printf '    %s[simulação]%s escrever %s\n' "$D" "$N" "$1" >&3; cat >/dev/null; return 0; fi
    mkdir -p "$(dirname "$1")" && cat >"$1"
}

has_systemd() { [ -d /run/systemd/system ] && have systemctl; }
unit_exists() { has_systemd && systemctl list-unit-files "$1" 2>/dev/null | grep -q "^$1"; }

free_kb() { df -Pk "${1:-/}" 2>/dev/null | awk 'NR==2{print $4}'; }
human()   { awk -v k="${1:-0}" 'BEGIN{ if (k<0) k=0; if (k>=1048576) printf "%.1f GB", k/1048576; else if (k>=1024) printf "%.0f MB", k/1024; else printf "%d KB", k }'; }

# Usuário "de verdade" (quem chamou o sudo) e a pasta pessoal dele.
REAL_USER="${SUDO_USER:-${DOAS_USER:-$(id -un)}}"
REAL_HOME=$(getent passwd "$REAL_USER" 2>/dev/null | cut -d: -f6)
[ -n "$REAL_HOME" ] || REAL_HOME=$(eval echo "~$REAL_USER")
REAL_UID=$(id -u "$REAL_USER" 2>/dev/null || echo 0)

as_user() {  # executa no ambiente gráfico do usuário (gsettings, kwriteconfig…)
    if [ "$(id -u)" = "$REAL_UID" ]; then "$@"; return; fi
    if have sudo; then
        sudo -u "$REAL_USER" env DBUS_SESSION_BUS_ADDRESS="unix:path=/run/user/$REAL_UID/bus" \
            XDG_RUNTIME_DIR="/run/user/$REAL_UID" HOME="$REAL_HOME" "$@"
    elif have runuser; then
        runuser -u "$REAL_USER" -- env DBUS_SESSION_BUS_ADDRESS="unix:path=/run/user/$REAL_UID/bus" \
            XDG_RUNTIME_DIR="/run/user/$REAL_UID" HOME="$REAL_HOME" "$@"
    fi
}

state_add() { [ "$DRY" = 1 ] && return 0; mkdir -p "$STATE_DIR"; echo "$1" >>"$STATE_DIR/$2"; }

# ------------------------------------------------------------------ sistema
PKG=""
detect_pkg() {
    for p in apt-get dnf yum pacman zypper apk xbps-install eopkg emerge; do
        if have "$p"; then PKG="$p"; return; fi
    done
}

distro_name() {
    if [ -r /etc/os-release ]; then . /etc/os-release; echo "${PRETTY_NAME:-$NAME}"; else uname -s; fi
}

mem_total_kb() { awk '/^MemTotal:/{print $2}' /proc/meminfo; }
mem_avail_kb() { awk '/^MemAvailable:/{print $2}' /proc/meminfo; }
has_battery()  { ls /sys/class/power_supply/BAT* >/dev/null 2>&1; }

root_disk() {   # nome do disco físico onde está o / (ex.: sda, nvme0n1)
    local src dev
    src=$(findmnt -no SOURCE / 2>/dev/null || awk '$2=="/"{print $1}' /proc/mounts | head -n1)
    dev=$(lsblk -no PKNAME "$src" 2>/dev/null | head -n1)
    [ -z "$dev" ] && dev=$(basename "$src" | sed -E 's/p?[0-9]+$//')
    # LVM / criptografia: sobe até o disco físico
    while [ -n "$dev" ] && [ ! -e "/sys/block/$dev/queue/rotational" ]; do
        local parent; parent=$(lsblk -no PKNAME "/dev/$dev" 2>/dev/null | head -n1)
        [ -z "$parent" ] || [ "$parent" = "$dev" ] && break
        dev=$parent
    done
    echo "$dev"
}

zram_active() { grep -q '^/dev/zram' /proc/swaps 2>/dev/null; }

# =============================================================================
#  1. DIAGNÓSTICO
# =============================================================================
diagnostico() {
    title "Diagnóstico — $(distro_name)"
    local cpu cores total avail used_pct
    cpu=$(awk -F: '/model name/{gsub(/^ +/,"",$2); print $2; exit}' /proc/cpuinfo)
    cores=$(nproc 2>/dev/null || grep -c ^processor /proc/cpuinfo)
    info "Processador: ${cpu:-desconhecido} (${cores} núcleos)"
    info "Kernel: $(uname -r)"

    total=$(mem_total_kb); avail=$(mem_avail_kb)
    used_pct=$(( (total - avail) * 100 / total ))
    if [ "$used_pct" -ge 85 ]; then bad "RAM: $(human "$avail") livres de $(human "$total") (${used_pct}% em uso)"
    else ok "RAM: $(human "$avail") livres de $(human "$total") (${used_pct}% em uso)"; fi

    if zram_active; then ok "zram (memória comprimida): ativa"
    elif [ "$total" -lt 8388608 ]; then warn "zram: desativada — com menos de 8 GB de RAM ela ajuda muito"
    else info "zram: desativada"; fi
    local swaps; swaps=$(awk 'NR>1{print $1" ("$3")"}' /proc/swaps | paste -sd, -)
    info "Swap: ${swaps:-nenhuma}  •  swappiness atual: $(cat /proc/sys/vm/swappiness 2>/dev/null)"

    local disk rot use
    disk=$(root_disk)
    rot=$(cat "/sys/block/$disk/queue/rotational" 2>/dev/null || echo "?")
    local virt=""; have systemd-detect-virt && virt=$(systemd-detect-virt 2>/dev/null)
    case "$disk" in vd*|xvd*) [ -z "$virt" ] && virt=vm;; esac
    [ "$virt" = none ] && virt=""
    if [ -n "$virt" ]; then
        info "Disco do sistema ($disk): disco virtual (máquina virtual: $virt)"
    else case "$rot" in
        1) bad "Disco do sistema ($disk): HD mecânico — trocar por SSD é, de longe, o maior ganho possível";;
        0) ok  "Disco do sistema ($disk): SSD/flash";;
        *) info "Disco do sistema: ${disk:-?}";;
    esac; fi
    [ -r "/sys/block/$disk/queue/scheduler" ] && info "Agendador de disco: $(cat "/sys/block/$disk/queue/scheduler")"
    use=$(df -P / | awk 'NR==2{gsub("%","",$5); print $5}')
    if [ "${use:-0}" -ge 90 ]; then bad "Partição /: ${use}% cheia — abaixo de 10% livre o sistema fica lento"
    elif [ "${use:-0}" -ge 80 ]; then warn "Partição /: ${use}% cheia"
    else ok "Partição /: ${use}% cheia ($(human "$(free_kb /)") livres)"; fi

    local t=""
    for z in /sys/class/thermal/thermal_zone*/temp; do
        [ -r "$z" ] || continue
        local v; v=$(cat "$z" 2>/dev/null); [ -n "$v" ] && [ "$v" -gt "${t:-0}" ] 2>/dev/null && t=$v
    done
    if [ -n "$t" ] && [ "$t" -gt 1000 ]; then
        t=$((t / 1000))
        if [ "$t" -ge 85 ]; then bad "Temperatura máxima: ${t} °C — o processador está reduzindo a velocidade (limpe o cooler)"
        elif [ "$t" -ge 70 ]; then warn "Temperatura máxima: ${t} °C"
        else ok "Temperatura máxima: ${t} °C"; fi
    fi

    local gov; gov=$(cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor 2>/dev/null)
    [ -n "$gov" ] && info "Modo do processador: $gov"
    have powerprofilesctl && info "Perfil de energia: $(powerprofilesctl get 2>/dev/null)"

    if has_systemd; then
        local boot; boot=$(systemd-analyze 2>/dev/null | head -n1 | sed 's/^Startup finished in //')
        [ -n "$boot" ] && info "Tempo de inicialização: $boot"
        local failed; failed=$(systemctl --failed --no-legend 2>/dev/null | wc -l)
        [ "$failed" -gt 0 ] && warn "$failed serviço(s) com falha (veja: systemctl --failed)"
        echo
        info "Serviços que mais atrasam a inicialização:"
        systemd-analyze blame 2>/dev/null | head -n 6 | sed 's/^/      /'
    fi

    echo
    info "Programas usando mais memória:"
    ps -eo rss=,comm= 2>/dev/null | sort -rn | head -n 6 |
        awk '{printf "      %8.0f MB  %s\n", $1/1024, $2}'
}

# =============================================================================
#  2. LIMPEZA
# =============================================================================
limpar() {
    title "Limpeza"
    local before_root before_home
    before_root=$(free_kb /); before_home=$(free_kb "$REAL_HOME")

    detect_pkg
    case "$PKG" in
        apt-get)
            ask "Limpar cache de pacotes e remover pacotes órfãos (apt)?" && {
                run apt-get clean -y >/dev/null
                run apt-get autoremove --purge -y >/dev/null && ok "apt: cache e órfãos removidos"; } ;;
        dnf|yum)
            ask "Limpar cache de pacotes e remover órfãos ($PKG)?" && {
                run "$PKG" clean all >/dev/null
                run "$PKG" autoremove -y >/dev/null && ok "$PKG: cache e órfãos removidos"; } ;;
        pacman)
            ask "Limpar cache de pacotes (mantém a versão instalada)?" && {
                if have paccache; then run paccache -rk1 >/dev/null; run paccache -ruk0 >/dev/null
                else run pacman -Sc --noconfirm >/dev/null; fi
                ok "pacman: cache limpo"; }
            local orf; orf=$(pacman -Qtdq 2>/dev/null)
            if [ -n "$orf" ] && ask "Remover $(echo "$orf" | wc -l) pacotes órfãos?"; then
                # shellcheck disable=SC2086
                run pacman -Rns --noconfirm $orf >/dev/null && ok "Órfãos removidos"
            fi ;;
        zypper)
            ask "Limpar cache de pacotes (zypper)?" && { run zypper -q clean --all && ok "zypper: cache limpo"; } ;;
        apk)
            ask "Limpar cache de pacotes (apk)?" && { run apk cache clean >/dev/null 2>&1; run rm -rf /var/cache/apk/*; ok "apk: cache limpo"; } ;;
        xbps-install)
            ask "Limpar cache e órfãos (xbps)?" && { run xbps-remove -Oy >/dev/null; run xbps-remove -oy >/dev/null; ok "xbps: limpo"; } ;;
        eopkg)
            ask "Limpar cache (eopkg)?" && { run eopkg dc >/dev/null; run eopkg rmo -y >/dev/null; ok "eopkg: limpo"; } ;;
    esac

    if have flatpak && ask "Remover runtimes Flatpak que nenhum app usa mais?"; then
        run flatpak uninstall --unused -y --noninteractive >/dev/null 2>&1; ok "Flatpak: runtimes sem uso removidos"
    fi

    if have snap; then
        local old; old=$(LANG=C snap list --all 2>/dev/null | awk '/disabled/{print $1" "$3}')
        if [ -n "$old" ] && ask "Remover $(echo "$old" | wc -l) versões antigas de Snaps?"; then
            echo "$old" | while read -r name rev; do run snap remove "$name" --revision="$rev" >/dev/null 2>&1; done
            ok "Snap: versões antigas removidas"
        fi
    fi

    if have journalctl && ask "Reduzir os logs do sistema (journal) para no máximo 100 MB?"; then
        run journalctl --vacuum-size=100M --vacuum-time=2weeks >/dev/null 2>&1; ok "Logs reduzidos"
    fi

    if ask "Limpar miniaturas, lixeira e caches antigos (30+ dias) de $REAL_USER?"; then
        run rm -rf "$REAL_HOME/.cache/thumbnails" "$REAL_HOME/.thumbnails"
        run rm -rf "$REAL_HOME/.local/share/Trash/files" "$REAL_HOME/.local/share/Trash/info"
        [ "$DRY" = 1 ] || mkdir -p "$REAL_HOME/.local/share/Trash/files" "$REAL_HOME/.local/share/Trash/info" 2>/dev/null
        [ "$DRY" = 1 ] || chown -R "$REAL_USER": "$REAL_HOME/.local/share/Trash" 2>/dev/null
        if [ -d "$REAL_HOME/.cache" ]; then
            if [ "$DRY" = 1 ]; then info "[simulação] apagar arquivos em ~/.cache sem acesso há 30+ dias"
            else
                find "$REAL_HOME/.cache" -xdev -type f -atime +30 -delete 2>/dev/null
                find "$REAL_HOME/.cache" -xdev -mindepth 1 -type d -empty -delete 2>/dev/null
            fi
        fi
        ok "Miniaturas, lixeira e caches antigos limpos"
    fi

    if [ "$(id -u)" = 0 ] && ask "Apagar temporários do sistema com mais de 10 dias (/var/tmp)?"; then
        [ "$DRY" = 1 ] || find /var/tmp -xdev -mindepth 1 -mtime +10 -delete 2>/dev/null
        ok "Temporários antigos removidos"
    fi

    local gained=$(( $(free_kb /) - before_root ))
    if [ "$(df -P "$REAL_HOME" | awk 'NR==2{print $1}')" != "$(df -P / | awk 'NR==2{print $1}')" ]; then
        gained=$(( gained + $(free_kb "$REAL_HOME") - before_home ))
    fi
    echo; ok "${B}Espaço liberado: $(human "$gained")${N}"
}

# =============================================================================
#  3. MEMÓRIA (zram + ajustes do kernel)
# =============================================================================
conf_set() {  # grava CHAVE=valor em /etc/acelerador.conf
    [ "$DRY" = 1 ] && return 0
    touch "$CONF"; sed -i "/^$1=/d" "$CONF"; echo "$1=$2" >>"$CONF"
}

install_boot_service() {
    write_file "$BOOT_BIN" <<'EOF'
#!/bin/sh
# Instalado pelo Acelerador Linux. Remova com: acelerador-linux.sh --desfazer
[ -r /etc/acelerador.conf ] && . /etc/acelerador.conf
case "$1" in
start)
    if [ "${ZRAM:-0}" = 1 ] && ! grep -q '^/dev/zram' /proc/swaps; then
        modprobe zram 2>/dev/null
        for alg in zstd lz4 lzo-rle lzo; do
            dev=$(zramctl --find --size "${ZRAM_MB}M" --algorithm "$alg" 2>/dev/null) && break
        done
        if [ -n "$dev" ]; then mkswap "$dev" >/dev/null && swapon -p 100 "$dev"; fi
    fi
    if [ -n "${GOVERNOR:-}" ]; then
        for g in /sys/devices/system/cpu/cpu*/cpufreq/scaling_governor; do echo "$GOVERNOR" >"$g" 2>/dev/null; done
    fi ;;
stop)
    for d in $(awk '/^\/dev\/zram/{print $1}' /proc/swaps); do swapoff "$d" && zramctl --reset "$d"; done ;;
esac
EOF
    [ "$DRY" = 1 ] || chmod 755 "$BOOT_BIN"
    if has_systemd; then
        write_file "$UNIT_FILE" <<EOF
[Unit]
Description=Acelerador Linux (zram e modo do processador)
DefaultDependencies=no
After=local-fs.target
Before=swap.target

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=$BOOT_BIN start
ExecStop=$BOOT_BIN stop

[Install]
WantedBy=multi-user.target
EOF
        run systemctl daemon-reload
        run systemctl enable acelerador.service >/dev/null 2>&1
    elif [ -d /etc/local.d ]; then           # OpenRC (Alpine, Gentoo)
        printf '#!/bin/sh\n%s start\n' "$BOOT_BIN" | write_file /etc/local.d/acelerador.start
        [ "$DRY" = 1 ] || chmod 755 /etc/local.d/acelerador.start
        have rc-update && run rc-update add local default >/dev/null 2>&1
    else
        warn "Sistema sem systemd/OpenRC: rode '$BOOT_BIN start' na inicialização manualmente"
    fi
}

memoria() {
    title "Memória"
    local total; total=$(mem_total_kb)
    local use_zram=0

    if zram_active; then
        ok "zram já está ativa (sua distribuição já cuida disso)"; use_zram=1
    elif ! have zramctl; then
        warn "zramctl não encontrado (pacote util-linux) — pulando zram"
    elif ask "Ativar zram (memória comprimida: cabe ~2x mais programas abertos sem travar)?"; then
        local mb=$(( total / 1024 ))
        [ "$total" -gt 4194304 ] && mb=$(( total / 2048 ))   # >4 GB: metade da RAM
        [ "$mb" -gt 8192 ] && mb=8192
        conf_set ZRAM 1; conf_set ZRAM_MB "$mb"
        install_boot_service
        if [ "$DRY" = 1 ]; then use_zram=1
        elif has_systemd; then systemctl restart acelerador.service 2>/dev/null; else "$BOOT_BIN" start; fi
        if [ "$DRY" = 1 ] || zram_active; then ok "zram de $(human $((mb * 1024))) ativa"; use_zram=1
        else warn "Não foi possível ativar a zram agora (o kernel pode não ter o módulo)"; fi
    fi

    if ask "Ajustar o kernel para priorizar os programas abertos (swappiness, cache e escrita em disco)?"; then
        local swp=10 pc=3
        [ "$use_zram" = 1 ] && { swp=100; pc=0; }
        write_file "$SYSCTL_FILE" <<EOF
# Instalado pelo Acelerador Linux. Remova com: acelerador-linux.sh --desfazer
# Com zram: swappiness alto (comprimir na RAM é rápido). Sem zram: baixo (evita usar o disco).
vm.swappiness = $swp
vm.page-cluster = $pc
# Mantém por mais tempo o cache de pastas/arquivos (navegação mais rápida).
vm.vfs_cache_pressure = 50
# Grava em disco em pedaços menores: evita travadas ao copiar arquivos grandes.
vm.dirty_background_ratio = 5
vm.dirty_ratio = 10
EOF
        if [ "$DRY" = 0 ]; then
            sysctl -q -p "$SYSCTL_FILE" >/dev/null 2>&1 || warn "Alguns valores só valem após reiniciar"
        fi
        ok "Kernel ajustado (swappiness=$swp)"
    fi
}

# =============================================================================
#  4. DISCO
# =============================================================================
disco() {
    title "Disco"
    if have fstrim; then
        if unit_exists fstrim.timer; then
            if systemctl is-enabled fstrim.timer >/dev/null 2>&1; then ok "TRIM semanal do SSD já está ativo"
            elif ask "Ativar TRIM semanal automático (mantém o SSD rápido)?"; then
                run systemctl enable --now fstrim.timer >/dev/null 2>&1; ok "TRIM semanal ativado"
            fi
        fi
        if ask "Executar TRIM agora?"; then run fstrim -a >/dev/null 2>&1; ok "TRIM executado"; fi
    fi

    if [ -d /etc/udev/rules.d ] && ask "Usar o melhor agendador de disco para cada tipo (HD=bfq, SSD=mq-deadline, NVMe=none)?"; then
        write_file "$UDEV_FILE" <<'EOF'
# Instalado pelo Acelerador Linux. Remova com: acelerador-linux.sh --desfazer
ACTION=="add|change", KERNEL=="sd[a-z]*|mmcblk[0-9]*", ATTR{queue/rotational}=="1", ATTR{queue/scheduler}="bfq"
ACTION=="add|change", KERNEL=="sd[a-z]*|mmcblk[0-9]*", ATTR{queue/rotational}=="0", ATTR{queue/scheduler}="mq-deadline"
ACTION=="add|change", KERNEL=="nvme[0-9]*n[0-9]*", ATTR{queue/scheduler}="none"
EOF
        if [ "$DRY" = 0 ]; then
            modprobe bfq 2>/dev/null
            for q in /sys/block/*/queue; do
                local dev want; dev=$(basename "$(dirname "$q")")
                case "$dev" in loop*|ram*|zram*|dm-*|md*|sr*) continue;; esac
                case "$dev" in nvme*) want=none;; *) [ "$(cat "$q/rotational")" = 1 ] && want=bfq || want=mq-deadline;; esac
                grep -qw "$want" "$q/scheduler" 2>/dev/null && echo "$want" >"$q/scheduler" 2>/dev/null
            done
        fi
        ok "Agendador de disco otimizado"
    fi
}

# =============================================================================
#  5. INICIALIZAÇÃO (serviços)
# =============================================================================
disable_svc() {  # disable_svc unidade "motivo"
    unit_exists "$1" || return 0
    systemctl is-enabled "$1" >/dev/null 2>&1 || return 0
    if ask "Desativar $1 ($2)?"; then
        run systemctl disable --now "$1" >/dev/null 2>&1 && state_add "$1" services && ok "$1 desativado"
    fi
}

inicializacao() {
    title "Inicialização"
    if ! has_systemd; then info "Sem systemd: nada a ajustar aqui"; return; fi
    disable_svc NetworkManager-wait-online.service "atrasa o boot esperando a internet; não é necessário em computador pessoal"
    disable_svc systemd-networkd-wait-online.service "atrasa o boot esperando a internet"
    [ -z "$(ls -A /sys/class/bluetooth 2>/dev/null)" ] && disable_svc bluetooth.service "não há Bluetooth neste computador"
    if have mmcli && mmcli -L 2>/dev/null | grep -qi "no modems"; then
        disable_svc ModemManager.service "não há modem 3G/4G neste computador"
    fi
    if have lpstat && [ -z "$(lpstat -v 2>/dev/null)" ]; then
        if unit_exists cups.service && systemctl is-enabled cups.service >/dev/null 2>&1 && \
            ask_no "Desativar o serviço de impressão (nenhuma impressora configurada)?"; then
            for u in cups.service cups.socket cups.path cups-browsed.service; do
                unit_exists "$u" && run systemctl disable --now "$u" >/dev/null 2>&1 && state_add "$u" services
            done
            ok "Impressão desativada (reative com --desfazer)"
        fi
    fi
    ok "Serviços revisados"
}

# =============================================================================
#  6. INTERFACE (animações) e PROCESSADOR
# =============================================================================
interface() {
    title "Interface"
    if have gsettings && as_user gsettings get org.gnome.desktop.interface enable-animations >/dev/null 2>&1; then
        if ask_no "Desligar as animações do GNOME (janelas abrem instantaneamente)?"; then
            run as_user gsettings set org.gnome.desktop.interface enable-animations false && state_add gnome anim
            ok "Animações do GNOME desligadas"
        fi
    fi
    local kw=""; have kwriteconfig6 && kw=kwriteconfig6; [ -z "$kw" ] && have kwriteconfig5 && kw=kwriteconfig5
    if [ -n "$kw" ] && [ -f "$REAL_HOME/.config/kdeglobals" ]; then
        if ask_no "Acelerar as animações do KDE Plasma (2x mais rápidas)?"; then
            run as_user "$kw" --file kdeglobals --group KDE --key AnimationDurationFactor 0.5 && state_add "$kw" anim
            ok "Animações do KDE 2x mais rápidas (vale no próximo login)"
        fi
    fi
    if have xfconf-query && as_user xfconf-query -c xfwm4 -p /general/box_move >/dev/null 2>&1; then
        info "XFCE já é leve — nada a ajustar"
    fi
}

processador() {
    title "Processador"
    if has_battery; then
        info "Notebook detectado: manter o modo equilibrado preserva a bateria e a temperatura."
        if have powerprofilesctl && ask_no "Usar o perfil 'desempenho' mesmo assim (melhor na tomada)?"; then
            run powerprofilesctl set performance && ok "Perfil de desempenho ativado"
        fi
        return
    fi
    if have powerprofilesctl; then
        if [ "$(powerprofilesctl get 2>/dev/null)" = performance ]; then ok "Perfil de desempenho já ativo"
        elif ask "Desktop: usar o perfil de energia 'desempenho'?"; then
            run powerprofilesctl set performance && ok "Perfil de desempenho ativado"
        fi
    elif grep -qw performance /sys/devices/system/cpu/cpu0/cpufreq/scaling_available_governors 2>/dev/null; then
        if [ "$(cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor)" = performance ]; then ok "Modo desempenho já ativo"
        elif ask "Desktop: deixar o processador sempre no modo 'desempenho'?"; then
            conf_set GOVERNOR performance; install_boot_service
            [ "$DRY" = 1 ] || "$BOOT_BIN" start
            ok "Processador em modo desempenho"
        fi
    else
        info "Controle de frequência não disponível (máquina virtual?)"
    fi
}

# =============================================================================
#  DESFAZER
# =============================================================================
desfazer() {
    title "Desfazendo todas as alterações do Acelerador"
    if has_systemd && [ -f "$UNIT_FILE" ]; then
        run systemctl disable --now acelerador.service >/dev/null 2>&1
        run rm -f "$UNIT_FILE"; run systemctl daemon-reload
    else
        [ -x "$BOOT_BIN" ] && run "$BOOT_BIN" stop
    fi
    run rm -f "$BOOT_BIN" "$CONF" "$SYSCTL_FILE" "$UDEV_FILE" /etc/local.d/acelerador.start
    if [ -f "$STATE_DIR/services" ]; then
        sort -u "$STATE_DIR/services" | while read -r u; do run systemctl enable --now "$u" >/dev/null 2>&1; done
        ok "Serviços reativados"
    fi
    if [ -f "$STATE_DIR/anim" ]; then
        while read -r w; do
            case "$w" in
                gnome) run as_user gsettings reset org.gnome.desktop.interface enable-animations ;;
                kwriteconfig*) run as_user "$w" --file kdeglobals --group KDE --key AnimationDurationFactor --delete ;;
            esac
        done <"$STATE_DIR/anim"
        ok "Animações restauradas"
    fi
    have powerprofilesctl && run powerprofilesctl set balanced 2>/dev/null
    run rm -rf "$STATE_DIR"
    ok "Tudo restaurado. Reinicie o computador para voltar 100% ao padrão."
}

# =============================================================================
#  MENU
# =============================================================================
tudo() {
    diagnostico; limpar; memoria; disco; inicializacao; interface; processador
    title "Concluído"
    ok "Reinicie o computador para aproveitar tudo."
    info "Para desfazer: sudo bash $0 --desfazer"
}

menu() {
    while true; do
        printf '\n%s⚡ Acelerador Linux %s%s  —  %s\n' "$G" "$VERSION" "$N" "$(distro_name)"
        cat <<EOF
  1) Otimização completa (recomendado)
  2) Diagnóstico
  3) Limpeza
  4) Memória (zram + kernel)
  5) Disco (TRIM + agendador)
  6) Inicialização (serviços)
  7) Animações da interface
  8) Processador
  9) Desfazer tudo
  0) Sair
EOF
        printf '  Escolha: '; local o; o=$(tty_read)
        case "$o" in
            1) tudo;; 2) diagnostico;; 3) limpar;; 4) memoria;; 5) disco;;
            6) inicializacao;; 7) interface;; 8) processador;; 9) desfazer;;
            0|q|"") exit 0;; *) warn "Opção inválida";;
        esac
    done
}

# ------------------------------------------------------------------ início
for a in "$@"; do
    case "$a" in
        -y|--sim) YES=1;;
        -n|--simular) DRY=1;;
        --tudo|--diagnostico|--limpar|--memoria|--disco|--inicializacao|--interface|--processador|--desfazer) ACTION="${a#--}";;
        -h|--help|--ajuda) sed -n '2,17p' "$0" 2>/dev/null | sed 's/^# \{0,1\}//'; exit 0;;
        -v|--version) echo "$VERSION"; exit 0;;
        *) echo "Opção desconhecida: $a (use --ajuda)"; exit 1;;
    esac
done

if [ "$(uname -s)" != Linux ]; then echo "Este script é só para Linux."; exit 1; fi

if [ "$(id -u)" != 0 ] && [ "$ACTION" != diagnostico ] && [ "$DRY" = 0 ]; then
    if [ -f "$0" ] && have sudo; then exec sudo -E bash "$0" "$@"
    elif [ -f "$0" ] && have doas; then exec doas bash "$0" "$@"
    else echo "Rode como administrador: sudo bash acelerador-linux.sh"; exit 1; fi
fi

case "$ACTION" in
    "") menu;;
    tudo) tudo;;
    *) "$ACTION";;
esac
