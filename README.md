# ⚡ Acelerador (Android)

App leve (sem anúncios, sem bibliotecas, sem serviço rodando escondido) que reúne as otimizações
que **realmente funcionam** em Android sem root.

| Função | O que faz de verdade |
|---|---|
| **Turbo de memória** | Fecha os processos parados em segundo plano de todos os apps (exceto teclado, launcher e papel de parede) e mostra a RAM liberada. Também existe como botão nas Configurações rápidas. |
| **Limpar cache de todos os apps** | Usa a função oficial do Android 11+ que apaga o cache de todos os apps de uma vez. |
| **Lixo e arquivos grandes** | Separa miniaturas, temporários, caches, registros, instaladores `.apk` e pastas vazias, e lista arquivos com 100 MB ou mais. Você marca o que apagar. Nunca mexe em `.nomedia` nem em `Android/`. |
| **O que mais ajuda agora** | Dicas conforme o estado do aparelho: espaço, calor, tempo sem reiniciar, memória e animações. |
| **Desfazer** | Volta animações e buscas aos valores originais; descongela e libera apps. |
| **Animações 0.5x / desligadas** | A melhoria mais perceptível: tudo abre e fecha mais rápido. |
| **Buscas Wi-Fi/Bluetooth em segundo plano** | Desliga as varreduras constantes de localização. |
| **Apps esquecidos** | Lista os apps sem uso há 30+ dias, do maior para o menor, com atalho para desinstalar/desativar. |
| **Temperatura** | Avisa quando a bateria está quente (o Android reduz a velocidade do processador). |
| **Otimização completa (sem cabo)** | Com o app gratuito Shizuku (ativado pela Depuração sem fio, Android 11+): recompila todos os apps, limpa cache, faz TRIM, acelera animações e encerra todos os processos em segundo plano — tudo pelo celular. |
| **Congelar / bloquear 2º plano** | Com Shizuku: desativa apps esquecidos ou impede que rodem em segundo plano. |
| **Modo máximo (ADB)** | Recompila todos os apps em modo rápido (`pm compile`), limpa cache e faz TRIM. |

## Instalar
1. Baixe `Acelerador.apk` (aba **Actions** → último build → *Acelerador-apk*).
2. Abra no celular e permita "instalar apps desconhecidos".

## Modo máximo (uma vez, pelo computador)
Ative *Opções do desenvolvedor → Depuração USB*, conecte o cabo e rode
`scripts/otimizar-adb.sh` (Linux/Mac) ou `scripts/otimizar-adb.bat` (Windows).
Isso também libera os botões de animação dentro do app.

## Compilar
```
./gradlew assembleRelease
```

---

# 🐧 Acelerador Linux

Script único para **qualquer distribuição** (Ubuntu, Mint, Debian, Fedora, Arch, Manjaro, openSUSE, Alpine, Void, Solus…).
Pergunta antes de cada mudança e tem `--desfazer`.

```bash
curl -fsSL https://raw.githubusercontent.com/AndreJundiai/AceleradorAndroid/ccr-ad7357b4-mj3v5g/linux/acelerador-linux.sh -o acelerador-linux.sh
sudo bash acelerador-linux.sh            # menu
sudo bash acelerador-linux.sh --tudo     # otimização completa
sudo bash acelerador-linux.sh --simular --tudo   # só mostra o que faria
sudo bash acelerador-linux.sh --desfazer # volta tudo ao padrão
```

| Módulo | O que faz |
|---|---|
| **Diagnóstico** | RAM, zram, swap, tipo de disco, espaço, temperatura, tempo de boot, serviços lentos e programas que mais usam memória. |
| **Limpeza** | Cache e órfãos do gerenciador de pacotes (apt/dnf/pacman/zypper/apk/xbps/eopkg), Flatpak sem uso, Snaps antigos, logs, miniaturas, lixeira e caches antigos. |
| **Memória** | Ativa **zram** (memória comprimida — o maior ganho em PCs com pouca RAM) e ajusta swappiness, cache e escrita em disco. |
| **Disco** | TRIM semanal do SSD e o melhor agendador para HD/SSD/NVMe. |
| **Inicialização** | Desativa esperas de rede no boot e serviços de hardware que você não tem (Bluetooth, modem, impressão). |
| **Animações** | GNOME sem animações / KDE 2x mais rápido (opcional). |
| **Processador** | Modo desempenho em desktops (notebooks ficam no equilibrado, para poupar bateria). |
