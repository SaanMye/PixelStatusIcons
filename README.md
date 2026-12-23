# Pixel Status Icons Lab 3.1.0

Módulo para dispositivos Samsung com One UI 9. O escopo está restrito ao processo principal da System UI. A versão migra as preferências locais da 1.1.3 e mantém o pacote `dev.saanmyetf.pixelstatusrev`.

## Instalação

1. Use um framework Xposed com suporte a libxposed API 102 e serviço de preferências remotas.
2. Para atualizar no mesmo pacote, use uma assinatura compatível com a versão instalada. O APK distribuído da 3.1.0 foi assinado com um certificado novo. Para substituir uma instalação com outro certificado, faça uma instalação limpa. O Android remove as preferências locais ao desinstalar.
3. Ative o módulo no escopo **System UI** no LSPosed. Na primeira instalação ou troca de versão, recarregue a System UI para carregar o código do módulo.
4. Ajuste a ordem, o modo SIM e a bateria. O Lab envia a configuração pelo serviço Xposed. No caminho CZIF, o módulo invalida os desenhos da bateria, usa o fluxo de estado de SIM da Samsung e reorganiza as Views existentes no processo atual. As preferências são enviadas mesmo sem root no app. Root permite confirmar o PID e a revisão e recarregar o módulo quando for necessário.

O modo **Automático** usa uma linha com um SIM e pode empilhar o sinal quando há dois SIMs e o firmware fornece o modelo de sinal empilhado. **1 SIM** escolhe a assinatura ativa de dados. **Duas linhas** preserva a aparência manual. A ordem, o modo SIM e a porcentagem são enviados ao mudar o controle. Grupos que o System UI ainda vai criar recebem a preferência atual. O recarregamento é usado para carregar o código de uma versão nova.

Em **Aparência**, a prévia usa os vetores e as dimensões do build, permite simular um ou dois SIMs e tocar a sequência de conexão do Wi-Fi. Em **Sistema**, a tabela **Ícones detectados** mostra as últimas substituições ou desenhos nativos observados por área. O botão **Atualizar status** inclui a revisão aplicada e as capacidades do firmware no diagnóstico. Áreas que ainda não foram observadas aparecem com traço.

O ícone do app é um vetor com quatro barras de sinal brancas e contorno escuro sobre área transparente. O launcher pode aplicar o tratamento visual do tema.

## Ajuste de tamanho e espaçamento

O sinal simples e o empilhado mantêm o desenho compacto de até 11,25 dp dentro da área de 15 dp de altura. O Wi-Fi usa o ponto de alinhamento da 1.1.3 para os níveis de sinal, avisos e portal de login. A sombra do QS recebe as dimensões do drawable. A cápsula da bateria segue a proporção do G84 e usa até 13 dp de altura, limitada ao espaço disponível. O terminal, o raio e os glifos de proteção e economia usam a mesma área lateral. Na barra legada, o Lab confere as dimensões intrínsecas e os limites de desenho quando a Samsung redimensiona a bateria ao atualizar a carga.

A barra e o cabeçalho do QS usam as margens de slots, bateria e indicadores de privacidade do sistema. O NFC usa o vetor do Lab, inclusive quando o ícone original vem de outro pacote. VoLTE e VoNR usam o desenho e as dimensões da operadora. Os indicadores de câmera, localização e gravação de voz usam os desenhos do G84.

## Implementação

- Entrada moderna `XposedModule`, escopo estático e hooks com tratamento protetivo de exceções. O build não inclui a biblioteca de API em tempo de execução.
- Configuração local do app e publicação pelo serviço remoto. Root é usado para reiniciar o processo e obter o diagnóstico.
- O sinal simples usa o estado de serviço e o indicador de dados da Samsung. No caminho Compose, cada estado tem seu próprio vetor. As duas linhas preservam os níveis de cada SIM e compartilham o recorte do aviso de dados do SIM primário. As medidas das barras partem de `StackedMobileIconDimensions` do G84.
- Na barra e no cabeçalho do painel, sinal e Wi-Fi ficam juntos antes da bateria. VoLTE, VoWiFi e demais slots ficam fora desse grupo. Em 1 SIM, o controlador prefere a assinatura de dados ativa e desabilita a combinação nativa de dois sinais. Em Duas linhas, o cabeçalho do QS usa o mesmo estado de empilhamento do firmware que a barra. A medição e o posicionamento do cabeçalho ignoram os ícones individuais enquanto o sinal empilhado está ativo.
- Vetores de tecnologia de rede com proporções do Moto G84, densidade local e limite da área disponível. No sinal empilhado, o Compose limita a arte ao tamanho intrínseco e a centraliza na linha. Para os selos substituídos pelo Lab, a camada de tráfego que a Samsung desenha sobre o selo fica oculta. No caminho de Views, a medida usa o ImageView do indicador e mantém a sombra do QS. Os estados específicos de dados desativados e indisponíveis usam os recursos do firmware.
- Renderização de bateria para View e Compose com cápsula, terminal, números, raio de carga e glifos de `BatteryFrame` e `BatteryGlyph` do G84. A cápsula de carga usa a cor, o tamanho mínimo animado e as curvas do G84. O Lab anima a largura e as opacidades da cápsula e do símbolo no mesmo relógio, encaixado no ciclo de conexão da One UI. A animação dura 500 ms na entrada e 383 ms na saída, com início da saída por volta de 3,5 s após a entrada. O tamanho da bateria estável permanece igual com e sem cabo.
- O contraste de ícones monocromáticos clássicos vale apenas para vetores que o Lab substituiu. Os ícones de privacidade e a cor dos demais slots usam o tratamento nativo da Samsung.
- O Wi-Fi usa a animação de conexão do G84, vetores de erro sem internet e a variante de portal quando a conexão Wi-Fi reporta login. Os modos reconhecidos no framework Android usam a mesma coleção de vetores da System UI. A prévia usa as dimensões e as formas da barra e permite simular Wi-Fi conectando, ausência de dados, carga e troca do SIM de dados. O Lab mantém o crédito ao Pixel Status Icons de Flexy.

## Verificação no aparelho

Confirme a prévia **Carregando**, depois conecte e desconecte o cabo algumas vezes na tela inicial e ao abrir o painel. Com bateria baixa, observe se o corpo do ícone e a porcentagem ficam estáveis durante transições. Alterne a ordem, o modo SIM e a porcentagem na barra, nas notificações e no QS expandido. O diagnóstico permite comparar o PID antes e depois dos ajustes.

## Build

Use JDK 17 ou mais recente, Python 3 com `cryptography`, Android SDK 37 e aapt2. O APK é construído diretamente das fontes deste ZIP. O build gera drawables Android, caminhos para o Canvas e SVGs da interface a partir das fontes em `art` e `src/main/res`. Nenhum APK-base é exigido.

- `ANDROID_JAR` aponta para `platforms/android-37/android.jar`.
- `AAPT2` aponta para o binário do aapt2. Esta versão foi compilada com 2.20-15087165.
- `R8_JAR` aponta para o D8/R8. Esta versão usa 8.13.17.
- `XPOSED_API`, `XPOSED_SERVICE` e `XPOSED_INTERFACE` apontam para o `classes.jar` extraído de cada AAR `io.github.libxposed` 102.0.0.
- `ANDROIDX_ANNOTATION` aponta para `androidx.annotation:annotation-jvm:1.9.1`.
- `SIGNING_DIR` aponta para um diretório privado com `private.pem` PKCS#8 e `certificate.der` X.509 correspondentes. As chaves ficam fora do ZIP. Use a chave original para aceitar atualizações no mesmo pacote.
- `OUTPUT` pode apontar para outro caminho absoluto de saída.

Execute `./build.sh`. A licença do Xposed Service distribuído com o app está em `src/main/resources/META-INF/LICENSE-libxposed.txt`.

## Verificação

`tests/StatusLayoutTest.java` cobre seleção de SIM, ordem dos slots, níveis e avisos do sinal móvel, a revisão e a geometria dos ícones. `tests/check_apk.py` recebe, em ordem, o APK compilado, a SystemUI Samsung CZIF e a SystemUI do Moto G84 do material fornecido. Confere os vetores dos estados, a geometria e os métodos usados pelos hooks. Requer `androguard`. `tests/check-browser.cjs` usa Playwright para testar a interface empacotada com um serviço simulado.

A ABI da System UI foi conferida no firmware CZIF do S25 FE. Os testes de interface usam um serviço simulado e não executam os hooks em um aparelho. Ainda falta confirmar a aplicação ao vivo com o QS aberto, a troca do chip de dados, a bateria com carregador conectado e a compatibilidade no S23 Ultra.
