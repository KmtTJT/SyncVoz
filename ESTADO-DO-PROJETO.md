# Estado do projeto

## Funcionando e testado no celular

- Bolinha flutuante com botões de microfone e alto-falante, expansível e arrastável.
- Leitura em voz alta que continua quando a tela é rolada.
- Seleção de texto pela árvore de acessibilidade no Chrome.
- OCR local com ML Kit bundled nos comentários do YouTube e no Internet Archive.
- A mensagem de seleção identifica o método usado. O texto reconhecido e o método OCR foram conferidos no YouTube e no Internet Archive.
- O contorno do bloco OCR agora cobre a primeira até a última linha no YouTube; os contornos azuis de teste também ficaram alinhados com as palavras.
- O destaque verde claro acompanha a frase falada no Chrome e no YouTube e some ao parar a leitura.

## Funcionando e confirmado no teste mais recente

- O destaque some quando a tela rola, enquanto a voz continua.
- No comentário do YouTube que falhava, o OCR passou a ler a primeira letra e também a frase curta seguinte.
- A junção do OCR reúne fragmentos próximos da mesma linha e linhas seguintes alinhadas, com espaçamento curto. Ela interrompe em rótulos de controles, horários, curtidas e linhas que parecem nomes de usuário.

## Ainda não funciona ou falta

- O destaque da palavra atual ainda não foi implementado; aguardar a correção e validação dos dois problemas de OCR.
- A função do microfone e o ícone associado ainda estão pendentes.
- A causa e o código de erro de captura do YouTube não foram observados: os testes mais recentes não tiveram falha de captura.

## Diagnóstico desta etapa

- A build de depuração registra em `LeitorOCRGeometry` os tamanhos da captura/display, a posição e tamanho da camada, o texto e as caixas dos blocos e linhas OCR, as linhas selecionadas e as caixas das palavras. O texto pode conter conteúdo visível na tela e fica somente no log local do aparelho.
- O diagnóstico antigo da árvore `LeitorA11yTree` foi removido após o OCR ser confirmado funcionando.
- A conversão das caixas OCR para as coordenadas do display e da camada foi testada e confirmada no YouTube.
- Os contornos azuis de teste por palavra foram removidos; a build atual marca somente a frase durante a leitura.
- A compilação `assembleDebug` passou, o APK foi instalado e os ajustes OCR e de rolagem foram confirmados no celular.

## Regras para mudanças futuras

- Não remover nem reescrever o fallback de OCR nem a seleção por acessibilidade sem pedido explícito.
- Mudar somente o necessário e avançar em passos pequenos.
- Compilar e pedir teste no celular depois de cada mudança.
- Ler este arquivo no começo de cada tarefa e atualizá-lo ao final, incluindo o que foi testado e o que falta.
