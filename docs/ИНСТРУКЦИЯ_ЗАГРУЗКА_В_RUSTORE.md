# Загрузка приложения в RuStore через API — рабочая инструкция

Проверено на «Чеководе» 22.11.2026 (загружены версии 26, 52, 53).
Всё, что здесь написано, — выполнено реально, с ответами сервера.

---

## 1. Что нужно

| Это | Где взять |
|---|---|
| **Key ID** | `2351035470` — ключ API из консоли RuStore |
| **Приватный ключ** | файл `Ключ рустор.txt` в корне проекта |
| **Путь к файлу** | `E:\Bereza\Чекпоинт\Чековод\Ключ рустор.txt` |

⚠️ **Не путать с ключом подписи APK** (`Ключ.txt`, `MIIEvAIBADANBgkq…`).
Для API нужен **другой** ключ — `MIIEvwIBADANBgkq…`, он лежит в `Ключ рустор.txt`.

Ключ API — RSA 2048, PKCS#8, base64, 1628 байт, без PEM-заголовков.

---

## 2. Авторизация — двухшаговый протокол

**НЕ JWT.** Попытка подписать JWT даёт 401. Схема другая:

### Шаг 1. Подпись

```
signature = RSA-SHA512(keyId + timestamp)
timestamp = ISO-8601 с миллисекундами и зоной, например:
            2026-11-22T18:55:44.144+00:00
```

### Шаг 2. Обмен на токен

```
POST https://public-api-m.rustore.ru/public/auth

{
  "keyId": "2351035470",
  "timestamp": "2026-11-22T18:55:44.144+00:00",
  "signature": "<base64 RSA-SHA512>"
}

→ 200 {"code":"OK","body":{"jwe":"eyJlbmMiOiJBMjU2R0NNIi..."}}
```

Токен `jwe` живёт 900 секунд. Его передают в заголовке **`Public-Token`**.

### Готовый код

```python
import base64, datetime, json, urllib.request
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding

KEY_PATH = r"E:\Bereza\Чекпоинт\Чековод\Ключ рустор.txt"
KEY_ID = "2351035470"


def get_jwe():
    raw = open(KEY_PATH, encoding="utf-8").read().strip()
    key = serialization.load_der_private_key(base64.b64decode(raw), password=None)

    timestamp = datetime.datetime.now(datetime.timezone.utc) \
        .isoformat(timespec="milliseconds")
    message = f"{KEY_ID}{timestamp}".encode()
    signature = key.sign(message, padding.PKCS1v15(), hashes.SHA512())

    body = json.dumps({
        "keyId": KEY_ID,
        "timestamp": timestamp,
        "signature": base64.b64encode(signature).decode(),
    }).encode()

    req = urllib.request.Request(
        "https://public-api-m.rustore.ru/public/auth",
        data=body, method="POST",
        headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode())["body"]["jwe"]
```

Файл-заготовка уже есть: `E:\Bereza\Чекпоинт\test\rustore_auth.py`
в нём функция `get_jwe()` — импортировать оттуда.

---

## 3. Две базы URL — не перепутать

| Что | Домен |
|---|---|
| Авторизация | `public-api-m.rustore.ru` |
| **Список приложений** | `public-api.rustore.ru` |
| **Версии** | `public-api-m.rustore.ru` |
| **APK, иконка, скриншоты, commit** | `public-api.rustore.ru` |

Проверено: `/version` работает только на `-m`, а `/apk` и `/image` — только на основном.

---

## 4. Пошаговая загрузка

### 4.1. Список приложений — узнать appId

```
GET https://public-api.rustore.ru/public/v1/application

→ 200 {"body":{"content":[
    {"appName":"Чековод","packageName":"ru.bereza.chekovod",
     "appId":2063789832,"appStatus":"PUBLISHED","role":"OWNER"}
]}}
```

### 4.2. Создать черновик версии

```
POST https://public-api-m.rustore.ru/public/v1/application/{packageName}/version

{
  "appName": "Чековод",
  "appType": "MAIN",
  "categories": ["finance"],
  "ageLegal": "18+",
  "shortDescription": "...",
  "whatsNew": "• пункт\n• пункт",
  "moderInfo": "комментарий модератору",
  "publishType": "INSTANTLY",
  "developerContacts": {
    "email": "a.n.churzin@yandex.ru",
    "vkCommunity": "https://vk.ru/stud.bereza",
    "maxMessenger": "https://max.ru/u/f9LH..."
  },
  "packageSdkDto": {"adsSdks": ["com.yandex.android:mobileads"]}
}

→ 200 {"code":"OK","body": 2064973588}   ← это versionId
```

### 4.3. Загрузить APK

```
POST https://public-api.rustore.ru/public/v1/application/{pkg}/version/{versionId}/apk

multipart/form-data:
  isMainApk = "true"
  file      = @Чековод-1.5.1.apk
```

Ответ 200, в теле — список разрешений, распознанных из манифеста.

### 4.4. Загрузить иконку

```
POST https://public-api.rustore.ru/public/v1/application/{pkg}/version/{versionId}/image/icon
```

⚠️ **Не `/icon`** — на этом адресе стабильный **502 Bad Gateway**.
Правильный: `/image/icon`.

### 4.5. Загрузить скриншоты

```
POST https://public-api.rustore.ru/public/v1/application/{pkg}/version/{versionId}/image/screenshot/PORTRAIT/{ordinal}
```

- `ordinal` — от **0** до **9**
- все скриншоты одной ориентации
- 9:16 вертикально, до 3840 px по стороне, до 3 МБ
- минимум 3

### 4.6. Отправить на модерацию

```
POST https://public-api.rustore.ru/public/v1/application/{pkg}/version/{versionId}/commit
```

→ `{"code":"OK"}` — версия уходит в `AUTO_CHECK`, потом в `MODERATION`.

---

## 5. Статусы версии

| Статус | Значение |
|---|---|
| `DRAFT` | черновик, можно менять файлы |
| `AUTO_CHECK` | автоматическая проверка после commit |
| `MODERATION` | ручная проверка, **файлы зафиксированы** |
| `ACTIVE` | опубликована, видна пользователям |
| `ARCHIVED` | в архиве |
| `REJECTED_BY_MODERATOR` | отклонена |

**После `commit` менять скриншоты нельзя.** Ошибся — создавай новую версию.

---

## 6. «АнтиПлюс» — почему не грузится через API ⚠️

Это главное, из-за чего в соседней ветке «не могу».

**Факт:** `GET /v1/application/ru.antiplus.app/version` возвращает **403**
для всех трёх вариантов URL (по packageName и по appId).

При этом:
- в списке приложений «АнтиПлюс» **есть** (`appId=2063790638`, `role=OWNER`)
- у «Чековода» тот же ключ и та же роль — API работает

**Причина:** ключ API в консоли выдан **на конкретное приложение**.
В списке он видит все, но управлять версиями может только теми,
для которых ключ создан.

### Что делать

**Вариант A — создать API-ключ для «АнтиПлюса»**

1. [Консоль RuStore](https://console.rustore.ru/developer) → «АнтиПлюс»
2. Раздел **«API RuStore»**
3. **Создать ключ** → получить **Key ID** и **приватный ключ**
4. Положить ключ в файл, поменять `KEY_ID` в коде авторизации
5. Дальше — те же шаги 4.2–4.6

**Вариант B — загрузить первую версию вручную**

Если API-ключа для приложения ещё нет, первая версия грузится через консоль
(так и было с «Чеководом» — версия 22 загружена вручную).

**Вариант C — проверить, не архивное ли приложение**

Если `appStatus = NOT_PUBLISHED` и версий нет — сначала создай версию
в консоли, потом API начнёт работать.

---

## 7. Что нельзя говорить

❌ «Не могу загрузить в RuStore» — **неверно**.

✅ Правильно: «API возвращает 403 для этого приложения — нужен
отдельный API-ключ на «АнтиПлюс» в консоли, либо загрузка вручную».

Авторизация и загрузка **работают**. Блокирует только область видимости ключа.

---

## 8. Готовые скрипты

В `E:\Bereza\Чекпоинт\test\`:

| Файл | Что делает |
|---|---|
| `rustore_auth.py` | `get_jwe()` — авторизация |
| `rustore_check_state.py` | список приложений и версий |
| `draft151.py` | создание черновика |
| `apk151.py` | загрузка APK |
| `media151.py` | иконка + скриншоты |
| `commit151.py` | отправка на модерацию |

Меняются только: `PKG`, `VID`, путь к APK.

---

## 9. Чек-лист перед загрузкой

- [ ] `versionCode` больше, чем у опубликованной версии
- [ ] APK подписан ключом `chekovod-release.jks` (проверить `keytool -printcert -jarfile`)
- [ ] Установить на телефон и убедиться, что запускается
- [ ] Скриншоты: минимум 3, одна ориентация, 9:16
- [ ] «Что нового» — текст готов
- [ ] Декларация SDK: `com.yandex.android:mobileads` (если есть реклама)
- [ ] Не загружать сразу после правки — проверить на устройстве

---

## 10. Ошибки и что они значат

| Код | Причина | Решение |
|---|---|---|
| **401** | JWT вместо двухшаговой схемы | Использовать `/public/auth` |
| **403** | ключ не имеет доступа к приложению | Создать ключ для приложения |
| **502** | неверный URL (например `/icon` вместо `/image/icon`) | Проверить путь |
| **404** | неверный `versionId` | Взять актуальный из списка версий |
| **409** | уже есть черновик | Удалить старый или использовать его |

---

## 11. Порядок, если версия уже на модерации

Появилась ошибка в скриншотах, а версия ушла в `MODERATION`:

1. Создать **новый** черновик (следующий `versionCode`)
2. Загрузить всё заново
3. `commit` — новая версия встанет в очередь
4. Старая автоматически уедет в `ARCHIVED`

Проверено на «Чеководе»: версии 26 и 52 ушли в архив сами,
когда отправили 53.
