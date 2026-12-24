# 2H4Y // STUFENLOS
Android-App: Medien-Lautstärke stufenlos regeln (0,1-%-Schritte), auch leiser als die kleinste Android-Stufe.

So geht es: Die App wählt die nächstlautere Android-Stufe und senkt den Rest über einen Effekt auf der Gesamtausgabe
(`DynamicsProcessing`, Ersatz: `Equalizer`) in dB ab. Es wird nie verstärkt.

GitHub Actions baut und testet (Emulator, API 29 und 34) unsigniert. Signiert wird außerhalb, der Schlüssel liegt
nicht im Repo. Die signierte APK kommt über den Zweig `stufenlos-release` als Release `stufenlos-N` heraus.
