Chingu Umpire System — обновление установщика Windows x64

1. Распакуйте архив поверх корня актуального локального репозитория
   Chingu Umpire System (рядом с главным pom.xml) с заменой файлов.
   Исходный код клиента/сервера и оформление не изменяются.
2. Выполните в PowerShell:
   python installer/windows/build.py
   Если ранее использовали параметры --maven, --makensis, --java-home,
   их можно использовать и сейчас.
3. Установщик появится в:
   installer/windows/build/Chingu-Umpire-System-Setup-0.1.0-x64.exe
   (или в --build-dir, если указан).

Сборка выполняет Maven clean install, затем собирает текущие зависимости.
Не используйте --skip-maven, если меняли исходники.

Обе установки включают драйвер USB-SERIAL CH340/CH341 (WCH 3.9.2024.9).
Драйвер не загружается на компьютере при установке, ESP не обязательно
подключать заранее. При установке подтвердите запрос UAC. Приложение
устанавливается для текущего пользователя, повышаются только права
системной утилиты pnputil. При отказе приложение всё равно установится,
но установщик предупредит, что драйвер не установлен.
Windows сама проверяет подпись и выбирает подходящий драйвер.
При деинсталляции программы системный драйвер остаётся в Windows.

При необходимости повторить отдельно, в PowerShell от администратора:
pnputil /add-driver "$env:LOCALAPPDATA\Programs\Chingu Umpire System\drivers\ch340\CH341SER.INF" /install

Источник драйвера:
https://www.catalog.update.microsoft.com/ScopedViewInline.aspx?updateid=537d53e2-68c8-4c60-a39e-2e17eccf2a0f
Исходный CAB:
https://catalog.s.download.windowsupdate.com/c/msdownload/update/driver/drvs/2024/12/d148221c-a849-4521-adab-75fe4eeaae9f_a88ef9d328c06688d2addaac6e1a501465c88326.cab
SHA-256 CAB: e0ad5d1fbca18e20b3a7a6befacabdc7238c95a6adbffa53e1b24614f2674929
Оригинальные файлы пакета сохранены без изменений; скрипт проверяет
SHA-256 каждого файла перед упаковкой. Не редактируйте INF и CAT.
