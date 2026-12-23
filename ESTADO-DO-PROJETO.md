# Estado do projeto

## Funcionando e testado no celular

- Bolinha flutuante com botões de microfone e alto-falante, expansível e arrastável.
- Leitura em voz alta que continua quando a tela é rolada.
- Seleção de texto pela árvore de acessibilidade no Chrome.
- OCR local com ML Kit bundled nos comentários do YouTube e no Internet Archive.
- A mensagem de seleção identifica o método usado. O texto reconhecido e o método OCR foram conferidos no YouTube e no Internet Archive.

## Ainda não funciona ou falta

- O contorno do bloco OCR aparece deslocado aproximadamente uma linha para baixo no YouTube.
- Falta o destaque da palavra durante a leitura; o contorno por palavra ainda precisa ser validado.
- A função do microfone e o ícone associado ainda estão pendentes.
- A causa e o código de erro de captura do YouTube não foram observados: os testes mais recentes não tiveram falha de captura.

## Regras para mudanças futuras

- Não remover nem reescrever o fallback de OCR nem a seleção por acessibilidade sem pedido explícito.
- Mudar somente o necessário e avançar em passos pequenos.
- Compilar e pedir teste no celular depois de cada mudança.
- Ler este arquivo no começo de cada tarefa e atualizá-lo ao final, incluindo o que foi testado e o que falta.
