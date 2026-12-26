# Acelerador (Android)

Diagnostica o celular com valores medidos no próprio aparelho e ajuda a liberar o que pesa.
Kotlin, Jetpack Compose, MVVM, coroutines e NDK. Android 8 ou mais novo, sem root e sem internet.

**Baixar:** [Acelerador.apk](https://github.com/AndreJundiai/AceleradorAndroid/releases/download/apk-latest/Acelerador.apk)

## O que faz

| Aba | Conteúdo |
|---|---|
| **Diagnóstico** | RAM, teste de gravação e releitura da RAM, espaço, velocidade e integridade do armazenamento (SHA-256), bateria, aquecimento, processador, falhas do próprio app e 13 testes guiados. |
| **Pesando** | Apps mais usados, espaço, cache e apps sem uso há 30 dias. Arquivos grandes, duplicados por SHA-256, APKs antigos e descartáveis. |
| **Otimizar** | Telas do Android para limpar cache e restringir bateria, animações e, com Shizuku, recompilação de apps. Mostra antes e depois. |
| **Histórico** | 50 últimos diagnósticos, comparação, exportação e compartilhamento. |

Regras: valor que não dá para medir aparece como "Não disponível neste aparelho". Defeito de hardware só é
apontado depois de 3 falhas em 3 tentativas. Nada é apagado sem lista e confirmação. O app não fecha outros apps.

## Código

| Arquivo | Papel |
|---|---|
| `model/Model.kt` | Itens, resultados, relatório e formatação |
| `model/Rules.kt` | Medição → OK, Atenção, Problema ou Não testado |
| `diag/DiagRunner.kt` | Medições automáticas |
| `diag/Native.kt`, `cpp/diagnostico.cpp` | RAM, cache de disco e CPU em C++ |
| `diag/Hardware.kt` | Som, microfone, sensores, vibração, Wi-Fi e Bluetooth |
| `data/HistoryStore.kt` | Histórico em JSON |
| `weigh/` | Uso dos apps, busca de arquivos, duplicados e exclusão segura |
| `optimize/` | Telas do sistema, animações e Shizuku |
| `ui/` | ViewModels e telas em Compose |

## Permissões

| Permissão | Para quê | Quando pede |
|---|---|---|
| `PACKAGE_USAGE_STATS` | Uso, espaço e cache por app | Aba Pesando, tela do Android |
| `MANAGE_EXTERNAL_STORAGE` (Android 11+), `READ/WRITE_EXTERNAL_STORAGE` (até o 10) | Buscar e apagar arquivos escolhidos; abrir a limpeza de cache do Android | Ao usar |
| `RECORD_AUDIO` | Teste do microfone | No teste |
| `REQUEST_DELETE_PACKAGES` | Abrir a desinstalação | O Android confirma |
| `VIBRATE`, `ACCESS_WIFI_STATE`, `ACCESS_NETWORK_STATE`, `BLUETOOTH` (até o 11) | Testes guiados | Automáticas |
| `WRITE_SECURE_SETTINGS` | Animações | Só por ADB ou Shizuku |

A câmera usa o app de câmera do celular e não precisa de permissão.

## Como testar cada função

| Função | Como conferir |
|---|---|
| RAM | Compare o total com `adb shell cat /proc/meminfo`. |
| Teste da RAM | Deve dar 0 erros. Antes de rodar, o app inverte um bit de propósito e só continua se o verificador acusar. Toque em Cancelar no meio. |
| Armazenamento | Rode duas vezes e compare no Histórico. O arquivo temporário não pode sobrar. |
| Bateria | `adb shell dumpsys battery set temp 437` deve mostrar 43,7 °C e Atenção. Depois, `adb shell dumpsys battery reset`. |
| Aquecimento | `adb shell cmd thermalservice override-status 3` deve mostrar Severo. Depois, `adb shell cmd thermalservice reset`. |
| Processador | Repita com o celular frio e quente. |
| Falhas do app | `adb shell am crash com.acelerador.android`, abra e repita: deve contar 1 erro. |
| Testes guiados | Responda "Não funcionou" 3 vezes: só na terceira vira Problema. |
| Duplicados | Copie um arquivo de mais de 1 MB. As duas cópias aparecem e uma não pode ser marcada. |
| Apagar | Confira a lista na confirmação e o espaço antes e depois. |
| Apps | Compare com Configurações → Apps → Armazenamento. |
| Antes e depois | Limpe o cache de um app pela tela dele e volte: a diferença aparece em Otimizar. |
| Relatório | Histórico → Salvar relatório. |

Automático: `./gradlew testReleaseUnitTest` e `scripts/smoke-test.sh diag|guided|files` com um emulador aberto e o
`Acelerador.apk` na pasta atual. O GitHub Actions roda tudo antes de publicar.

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
