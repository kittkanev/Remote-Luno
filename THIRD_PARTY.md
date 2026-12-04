# Third-party data

The original Remote Luno source code is licensed under [0BSD](LICENSE).
That license does not relicense third-party material.

- The bundled infrared command catalog is derived from [Flipper IRDB](https://github.com/flipperdevices/IRDB). Its [MIT notice](assets/IRDB-LICENSE.txt) and [source revision](assets/IRDB-REVISION.txt) are retained.
- The offline handset name index contains factual device identifier-to-name mappings derived from the [Google Play supported device list](https://support.google.com/googleplay/answer/1727131). See [source and snapshot digest](assets/PHONE-MODELS-SOURCE.txt). The index uses no Google Play app code. No rights to third-party brands, logos or upstream data are granted by the project license.

Release archives do not include the official APK signing key. An APK signed with a different key cannot update the official installation.

- Профили кондиционеров импортируются из [SmartIR](https://github.com/smartHomeHub/SmartIR) (MIT). Сборка сохраняет [уведомление MIT](assets/SMARTIR-LICENSE.txt) и [ссылки на источники](assets/AC-SOURCE.txt).
- Дополнительные ИК-команды проекторов используют тот же снимок Flipper IRDB. Команды для InFocus IN5148HD и LightPro Genesis III/IV/Vista II основаны на заводских таблицах ИК-кодов; названия и источники перечислены в [генераторе](tools/projector_catalog.py).
