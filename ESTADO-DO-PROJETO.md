# Estado do projeto SyncVoz

Aplicativo nativo Android em Kotlin. Estado revisado em 25/12/2026.

## Identidade visual

- Nome exibido no app, na caixa flutuante e no serviço de Acessibilidade: **SyncVoz**.
- Ícone adaptável atualizado com a nova arte em `logo/transforma-esse-ico-para-mim-em-um-ícone-para-andr.png`, composição centralizada para preservar a marca na máscara circular e demais formas do launcher.
- Recursos `ic_launcher`, `ic_launcher_round` e camadas adaptáveis disponíveis nas densidades Android mdpi, hdpi, xhdpi, xxhdpi e xxxhdpi.
- O `applicationId` e o pacote Kotlin foram mantidos para preservar a instalação existente e as configurações de Acessibilidade.

## Funciona e foi testado

| App | Recursos confirmados |
| --- | --- |
| Chrome | Seleção pela árvore de acessibilidade, leitura em voz alta, destaque de frase e envio ao campo focado. O realce da palavra não foi confirmado neste app. |
| YouTube | Seleção e leitura de comentários por OCR local, destaque de frase e envio de texto. O realce da palavra atual não funciona. |
| Instagram | Destaque da palavra durante a leitura; envio em campo vazio também foi testado. |
| TikTok | Destaque da palavra durante a leitura; envio em campo vazio também foi testado. |
| WhatsApp | Destaque da palavra durante a leitura. |
| Internet Archive | Seleção/leitura de texto aberto, inclusive com OCR quando necessário. |

Também foram testados no celular a bolinha flutuante, o ditado contínuo e a caixa de ditado. A caixa cresce até cerca de 40% da tela e rola internamente; o botão de ampliar alterna para até cerca de 75%. Ouvir começa no início e acompanha a palavra; o ditado mantém o final visível. A caixa se reposiciona acima do teclado e evita o campo externo focado quando acessibilidade fornece seus limites. Continua arrastável, e os botões de microfone, Ouvir e Enviar foram preservados.

## Limitações conhecidas

- No WhatsApp, Enviar acrescenta também a dica “Mensagem” em campo vazio. Não há correção segura confirmada: o app não identifica esse conteúdo como dica de forma confiável, e texto real igual à dica precisa ser preservado.
- No YouTube, o destaque da frase funciona, mas o destaque da palavra atual não.
- Se um app/tela bloquear a captura, o Android pode recusar o screenshot e o fallback OCR não funciona. O app informa o erro e não tenta contornar a proteção.
- Livros emprestados, autenticados ou protegidos do Internet Archive não são lidos. O projeto não contorna proteções; o foco é conteúdo aberto/domínio público.
- O realce de palavra depende do `onRangeStart` do TTS e de posições de texto disponíveis pela acessibilidade ou OCR. Sem geometria, fica somente o destaque de frase.
- O reconhecedor de voz escolhido pelo Android pode enviar áudio pela internet (por exemplo, ao Google). O app não envia o texto lido nem grava o áudio. O OCR bundled do ML Kit processa a captura em memória, offline.

## Pendente

- Tela de configurações para velocidade, voz, cor de destaque e tamanho da bolinha.
- Investigar/corrigir o realce de palavra no YouTube e validar esse recurso no Chrome.
- Testar o app no Facebook.
- Investigar uma solução segura para a dica “Mensagem” do WhatsApp.

## Compilação, instalação e commits

- Instruções do zero para JDK 17, Android SDK, compilação e instalação por ADB: [README.md](./README.md).
- Build `assembleDebug` aprovada; a versão mais recente foi instalada e testada no celular.
- `57825aa` — melhoria da caixa de ditado, botões de ampliar/reduzir e ajuste de envio baseado em dica.
- `dd1420c` — destaque de palavra durante a leitura da tela.
- `15abd5e` — caixa de ditado compacta e arrastável, aprovada anteriormente.

## Permissões

- Sobreposição: exibir a bolinha e a caixa sobre outros apps.
- Acessibilidade: obter texto/posições quando o app os expõe e, como fallback, pedir captura de tela para OCR.
- Microfone: somente para ditado, após a pessoa iniciar essa função.
