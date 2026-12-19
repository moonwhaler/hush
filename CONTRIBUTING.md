# Contributing

Bug reports and ideas are welcome as [issues](https://github.com/moonwhaler/hush/issues). A bug
report is most useful with the Hush version, the Android version, the phone model and the steps
that lead to the problem.

Sound packs live in their own repository, [hush-sounds](https://github.com/moonwhaler/hush-sounds).

## Pull requests

- One topic per pull request. An issue first saves work on larger changes.
- New behaviour comes with tests: unit tests in `app/src/test`, interface tests in `app/src/androidTest`.
- Texts in the app exist in English (`values/strings.xml`) and German (`values-de/strings.xml`).
- A change to the database needs a new version with a migration and its exported schema in `app/schemas`.
- Hush works without accounts, analytics, crash reporting and Google Play services.

These checks pass before a pull request opens:

```sh
./gradlew spotlessCheck lintDebug testDebugUnitTest
```

`./gradlew spotlessApply` formats the code. The interface tests need a device or an emulator:

```sh
./gradlew connectedDebugAndroidTest
```

## License

Contributions are released under the [GNU GPL v3](LICENSE), the license of Hush.
