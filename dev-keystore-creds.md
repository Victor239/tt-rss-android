# Dev Keystore Credentials

Keystore file: `dev-victor-release.jks`

| Field          | Value         |
|----------------|---------------|
| Store password | `victor123`   |
| Key alias      | `victor`      |
| Key password   | `victor123`   |

## Build usage

```
./gradlew :org.fox.ttrss:assembleSigned \
  -PSIGNING_STORE_FILE=../dev-victor-release.jks \
  -PSIGNING_STORE_PASSWORD=victor123 \
  -PSIGNING_KEY_ALIAS=victor \
  -PSIGNING_KEY_PASSWORD=victor123
```
