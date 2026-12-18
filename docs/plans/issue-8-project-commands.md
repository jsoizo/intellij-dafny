# Issue #8 プロジェクト検証、ビルド、実行の計画

## 目標と変更範囲

目標は [Issue #8](https://github.com/jsoizo/intellij-dafny/issues/8) の要求を満たすことです。IntelliJ から `dfyconfig.toml` を対象に Dafny プロジェクト全体を検証、ビルド、実行し、検証失敗から該当ソースを開けるようにします。

最小変更は既存の Dafny 実行設定を拡張し、Dafny CLI の `verify`、`build`、`run` を同じ Run ツールウィンドウで起動することです。診断リンクはコンソールフィルタだけで実現します。新しい診断サービス、結果ツールウィンドウ、TOML パーサは追加しません。

この文書の `P1` と `P2` は計画上の PR ID です。実装は実行者の明示的な開始指示まで行いません。

## マージ順と依存関係

| PR | 変更 | 依存 | マージ前レビュー |
| --- | --- | --- | --- |
| P1 | 既存実行設定でプロジェクトの検証、ビルド、実行を可能にする | `origin/main` | 必須。操作選択とコンテキストメニューを実行者が確認する |
| P2 | Dafny 診断のソースリンクを追加する | P1 | 必須。未オープンファイルへの遷移を実行者が確認する |

```text
origin/main
└── P1: project command configurations
    └── P2: diagnostic source links
```

P2 は P1 と同じ実行設定と統合テストを変更するため、独立ブランチにはしません。P1 のレビューとマージ後に P2 を `origin/main` へリベースします。

## 調査結果と設計判断

### 既存実装

- `DafnyRunConfiguration.kt` は `dafny run [options] <source.dfy>` を実行し、作業ディレクトリをソースの親ディレクトリに設定します。
- `DafnyRunConfigurationProducer.kt` は `.dfy` の PSI だけを受け付けます。`dfyconfig.toml` から実行設定を作れません。
- Run コンソールに Dafny 診断用のフィルタはありません。
- LSP の検証状態はメソッド単位です。CLI のプロジェクト検証に必要な処理ではないため変更しません。
- 実行可能ファイルの探索には既存の `findDafny` を使えます。LSP 専用の `serverArguments` は CLI に渡しません。

### Dafny 4.11.0 プロトタイプ

使い捨てプロトタイプは次のディレクトリにあります。製品コードは含みません。

```text
/private/var/folders/fm/y6py5z_j0vn68sjyq10rms0c0000gn/T/opencode/intellij-dafny-issue-8-prototype
```

実測した結果は次のとおりです。

- `dafny verify dfyconfig.toml` は `includes` の複数ファイルを検証し、`excludes` の失敗を無視しました。
- `function-syntax = "3"` を `[options]` に指定すると、デフォルトでは失敗する `function method` を受け付けました。終了コードは 0 でした。
- 検証失敗時の終了コードは 4 でした。診断は作業ディレクトリからの相対パスを含みました。
- 診断の行番号は 1 始まりで、列番号は 0 始まりでした。
- 設定で `use-basename-for-filename = true` を指定しても、コマンドラインの `--use-basename-for-filename=false` がディレクトリ付きの診断へ戻しました。このオプションは Dafny 4.0 の文書にも存在します。
- Python ターゲットの `dafny build dfyconfig.toml` は終了コード 0 で生成物を作りました。`dafny run dfyconfig.toml` は `project value 42` を出力しました。

代表的な診断は次の形式です。

```text
src/Related.dfy(3,0): Error: a postcondition could not be proved on this return path
src/Related.dfy(2,10): Related location: this is the postcondition that could not be proved
```

### データ形状

既存の `DafnyRunConfigurationType` と永続化形式を維持し、次の 3 概念だけを追加します。

- `DafnyOperation` は `VERIFY`、`BUILD`、`RUN` を持ち、CLI 引数と UI ラベルを一カ所で定義します。
- `DafnyTarget` は検証済みの `SourceFile` または `ProjectFile` を表し、対象ファイルと親ディレクトリを保持します。`ProjectFile` は名前が厳密に `dfyconfig.toml` のローカルファイルだけを受け付けます。
- `DafnyInvocation` は操作、対象、追加オプション、Dafny 実行可能ファイルをまとめます。永続化された文字列からこの形へ変換する場所でパスと操作を検証します。

永続化項目の既存名 `filePath` は互換性のため変更しません。新しい `operation` のデフォルトは `RUN` にし、既存の実行設定は移行なしで従来どおり動かします。

### 検討した別案

- 別の `DafnyProjectConfigurationType` を追加する案は不採用です。設定エディタ、プロセス生成、ツールチェーン探索の所有者が増え、既存設定との互換性も別に管理する必要があります。
- 専用の診断ストアと結果ツールウィンドウを追加する案は不採用です。Issue の遷移要件は Run コンソールのリンクで満たせます。永続結果には編集後の位置ずれ、キャンセル、複数設定の無効化が必要になります。
- 現在の `.dfy` から最も近い `dfyconfig.toml` を自動探索する案は今回の範囲外です。入れ子設定と `includes` の解釈をプラグイン側で推測せず、ユーザーが操作した設定ファイルを明確な対象にします。

### コマンドとライフサイクル

コマンドの形を次の 1 規則に統一します。

```text
dafny <verify|build|run> [Dafny options] --use-basename-for-filename=false <absolute target>
```

- 作業ディレクトリは対象の親ディレクトリにします。診断の相対パスもこのディレクトリから解決します。
- TOML の `includes`、`excludes`、`base`、`options` は Dafny CLI だけが解釈します。
- `--use-basename-for-filename=false` は診断の遷移に必要な表示指定です。追加オプションの後に置き、設定ファイルの basename 指定より優先させます。検証、ビルド、実行の意味は変更しません。
- IntelliJ の通常の実行経路を使い、ドキュメント保存、停止、再実行をプラットフォームに任せます。独自のプロセス管理サービスは追加しません。
- プログラム引数、JSON 診断、エディタへのインライン診断、結果の永続化は今回の範囲外です。

## P1 プロジェクトの検証、ビルド、実行

### 依存と変更ファイル

- [ ] `origin/main` から作る。計画時点の base は `1566a2e`。
- [ ] `src/main/kotlin/com/jsoizo/intellij/dafny/run/DafnyRunConfiguration.kt` を変更する。
- [ ] `src/main/kotlin/com/jsoizo/intellij/dafny/run/DafnyRunConfigurationProducer.kt` は既存の単一ファイル実行を維持する。
- [ ] `src/main/kotlin/com/jsoizo/intellij/dafny/run/DafnyProjectConfigurationProducer.kt` を追加する。
- [ ] `src/main/resources/META-INF/plugin.xml` に 3 つのプロジェクト用実行設定プロデューサを登録し、機能説明を更新する。
- [ ] `src/test/kotlin/com/jsoizo/intellij/dafny/run/DafnyRunConfigurationTest.kt` を更新する。
- [ ] `src/test/kotlin/com/jsoizo/intellij/dafny/run/DafnyProjectConfigurationProducerTest.kt` を追加する。
- [ ] `src/test/kotlin/com/jsoizo/intellij/dafny/run/DafnyProjectCommandIntegrationTest.kt` を追加する。
- [ ] `README.md` にプロジェクト操作と設定オプションの優先順位を記載する。
- [ ] Gradle の依存関係と LSP の実装コードは変更しない。

### 実装チェックリスト

- [ ] `DafnyOperation` を追加し、永続化された未知の操作名を設定エラーにする。
- [ ] 対象解決を拡張し、既存の `.dfy` と厳密な名前の `dfyconfig.toml` を受け付ける。ディレクトリ、他の TOML、存在しないファイルを拒否する。
- [ ] 設定エディタに操作選択を追加し、ファイル選択で `.dfy` と `dfyconfig.toml` を選べるようにする。
- [ ] コマンド生成を共通化し、3 操作とも絶対対象パス、追加オプション、basename 無効化、親作業ディレクトリを適用する。
- [ ] `dfyconfig.toml` のコンテキストから `Verify <directory>`、`Build <directory>`、`Run <directory>` の 3 設定を生成する。
- [ ] 各実行設定プロデューサの `setupConfigurationFromContext` で `operation` を設定する。`isConfigurationFromContext` は `filePath` と `operation` の両方を比較し、既存の `.dfy` プロデューサは `RUN` だけを一致させる。
- [ ] `.dfy` の既存コンテキストは `Run` だけを生成し、既存名 `Hello World` の形式を維持する。
- [ ] 既存の `ProcessHandlerFactory`、`CommandLineState`、Run ツールウィンドウを使う。
- [ ] `dfyconfig.toml` の内容をプラグインで読み、再解釈しない。

### 単体と統合検証

- [ ] 既存の単一ファイルテストを保ち、保存済み設定に `operation` がない場合は `RUN` になることを確認する。
- [ ] 3 操作のコマンド引数、絶対パス、作業ディレクトリ、追加オプション順、basename 無効化を確認する。
- [ ] 設定ファイルのコンテキストに 3 つの実行設定プロデューサがあり、他の `.toml` と普通のテキストにはないことを確認する。
- [ ] 同じ設定ファイルの 3 操作がそれぞれ正しい既存設定へ一致し、`.dfy` の `VERIFY` または `BUILD` 設定が Run コンテキストへ一致しないことを確認する。
- [ ] 不正な操作名、他の TOML、欠落ファイル、ディレクトリが実行前エラーになることを確認する。
- [ ] 実際の Dafny 4.11.0 を使う統合テストで、`includes` の成功メソッドを検証し、`excludes` の `assert false` が出力されないことを確認する。
- [ ] 成功 fixture で `function-syntax = "3"` の `function method` が検証されることを確認する。失敗 fixture では、設定の basename 指定を無効化したディレクトリ付き診断を確認する。
- [ ] 次の対象テストを通す。

```sh
./gradlew test --tests '*DafnyRunConfigurationTest' --tests '*DafnyProjectConfigurationProducerTest' --tests '*DafnyProjectCommandIntegrationTest'
```

- [ ] CI と同じ全体検証を通す。

```sh
./gradlew test buildPlugin verifyPluginStructure verifyPlugin
```

### 実機検証

- [ ] `./gradlew runIde` でプラグインを起動し、Dafny 4.11.0 と Python ターゲットの fixture を開く。
- [ ] fixture の `dfyconfig.toml` には 2 つ以上の有効なソース、`excludes` だけに置いた失敗、`function-syntax = "3"`、`target = "py"` を用意する。
- [ ] `dfyconfig.toml` のコンテキストメニューから Verify、Build、Run を開始できることを確認する。他の TOML にはこれらが出ないことを確認する。
- [ ] Verify が終了コード 0 で、有効なソースを検証し、除外ファイルの失敗を表示しないことを確認する。
- [ ] Build が終了コード 0 で、Dafny が生成した Python ファイルが存在することを確認する。
- [ ] Run が `project value 42` を表示し、Run ツールウィンドウの Stop と Rerun が動くことを確認する。
- [ ] ソースを未保存のまま変更して Run し、CLI が新しい内容を使うことを確認する。
- [ ] 既存の単一 `.dfy` 実行設定が従来どおり動くことを確認する。
- [ ] 実行者が操作名、設定エディタ、コンテキストメニューをレビューしてからマージする。

### 性能とリソース検証

- [ ] 編集前に `origin/main` の基準値を記録する。疑似 `dafny` 実行ファイルに引数と呼び出し回数を記録させ、単一ファイル実行 1 回につき先頭のサブコマンドが `run` の呼び出しが 1 回であることを確認する。
- [ ] 同じ計測用スクリプトを各操作に適用し、1 回の実行で選択したサブコマンドの呼び出しがちょうど 1 回であることを確認する。
- [ ] エディタを開いたとき、コンテキストメニューを列挙したとき、設定を編集したときは、`verify`、`build`、`run` の呼び出しが 0 回であることを確認する。
- [ ] `server` と `--version` は既存の LSP 起動とツールチェーン解決が呼ぶため、この判定から除外する。対象 CLI の重複起動または UI 操作での起動を不合格とする。

## P2 検証失敗からソースへの遷移

### 依存と変更ファイル

- [ ] P1 のレビュー、マージ、全検証が完了している。
- [ ] P1 後の `origin/main` から作る。
- [ ] `src/main/kotlin/com/jsoizo/intellij/dafny/run/DafnyConsoleFilter.kt` を追加する。
- [ ] `src/main/kotlin/com/jsoizo/intellij/dafny/run/DafnyRunConfiguration.kt` のコンソール構築にフィルタを追加する。
- [ ] `src/test/kotlin/com/jsoizo/intellij/dafny/run/DafnyConsoleFilterTest.kt` を追加する。
- [ ] `src/test/kotlin/com/jsoizo/intellij/dafny/run/DafnyProjectCommandIntegrationTest.kt` に実際の診断を使う遷移テストを追加する。
- [ ] `README.md` に診断リンクの操作を記載する。
- [ ] LSP 診断、エディタマークアップ、診断の永続状態は変更しない。

### 実装チェックリスト

- [ ] `path(line,column):` の後ろに明示的な診断種別がある行だけを解析する。許可集合は `Error:`、`Warning:`、`Info:`、`Related location:` とし、通常出力、進行表示、ソース抜粋にはリンクを付けない。
- [ ] パス部分を最長一致で解析し、空白と括弧を含むファイル名を許可する。Windows のドライブレターを含む構文もパーサテストで扱う。
- [ ] 行番号だけを 1 減らし、列番号はそのまま `OpenFileDescriptor` へ渡す。
- [ ] 絶対パスはそのまま使い、相対パスは実行コマンドの作業ディレクトリから解決する。
- [ ] `Filter.Result` のハイライト範囲を `path(line,column)` に限定し、`OpenFileHyperlinkInfo` または同等の公開 API で遷移する。
- [ ] 削除済み、未解決、非ローカルのパスではコンソール本文を保持し、無効な遷移や例外を起こさない。
- [ ] 同じフィルタを Verify、Build、Run、既存の単一ファイル実行に適用する。

### 単体と統合検証

- [ ] 相対パス、絶対パス、空白、括弧、Windows のドライブレター、関連位置のパーサテストを通す。許可した 4 種類の診断にリンクを付けることを確認する。
- [ ] ソース抜粋、Boogie 出力、不完全な位置、許可集合外の診断種別をリンクしないことを確認する。実在する `src/Main.dfy(1,0): ordinary output` のように位置形式だけを持つプログラム出力もリンクしないことを確認する。
- [ ] ハイライトの offset が `entireLength` を基準に正しいことを確認する。
- [ ] 未オープンの `src/Related.dfy` に対し、`(3,0)` は 3 行目の列 0、`(2,10)` は 2 行目の `false` を開くことを確認する。
- [ ] 実際の Dafny 4.11.0 で事後条件の検証失敗を生成し、コンソールフィルタ経由の遷移を確認する。
- [ ] 存在しないパスでも診断文字列が消えず、例外が出ないことを確認する。
- [ ] 次の対象テストを通す。

```sh
./gradlew test --tests '*DafnyConsoleFilterTest' --tests '*DafnyProjectCommandIntegrationTest'
```

- [ ] CI と同じ全体検証を通す。

```sh
./gradlew test buildPlugin verifyPluginStructure verifyPlugin
```

### 実機検証

- [ ] `./gradlew runIde` で P1 の fixture に `Related.dfy` を追加し、ファイルを開かずに `Verify <directory>` を実行する。
- [ ] Run コンソールに検証エラーと関連位置が表示され、終了コードが 4 であることを確認する。
- [ ] `(3,0)` のリンクをクリックし、`Related.dfy` が新しく開き、3 行目の `{` に移動することを確認する。
- [ ] `(2,10)` のリンクをクリックし、2 行目の `false` に移動することを確認する。
- [ ] 空白を含むプロジェクトパスでも同じ遷移が動くことを確認する。
- [ ] 通常の Run 出力に誤ったリンクが付かないことを確認する。
- [ ] 実行者がリンク範囲と遷移位置をレビューしてからマージする。

### 性能とリソース検証

- [ ] 編集前に `origin/main` の基準値を記録する。既存コンソールは診断パス解決のための VFS 検索を 0 回行うことを確認する。
- [ ] 呼び出し回数を記録するリゾルバを使い、10,000 行の通常出力と 100 行の診断をフィルタへ入力する。
- [ ] 通常出力では VFS 検索が 0 回、診断では 1 行につき高々 1 回であることを確認する。
- [ ] 通常行で検索が発生した場合、または 1 診断行で 2 回以上発生した場合を不合格とする。ファイル探索の回数を制限し、出力処理の負荷を入力行数に比例させる。

## Issue の受け入れ条件

- [ ] `dfyconfig.toml` から Verify、Build、Run を直接開始できる。
- [ ] 対象ファイルとオプションの解決を Dafny CLI が行い、複数ファイルと `excludes` が機能する。
- [ ] 各操作が Run コンソールに出力と終了状態を表示し、停止と再実行ができる。
- [ ] 検証失敗と関連位置のリンクが、未オープンファイルの正しい行と列を開く。
- [ ] 既存の単一ファイル実行設定と LSP メソッド検証が後退しない。
- [ ] P1、P2 それぞれの単体、実機、リソース検証が完了し、CI が成功する。

## 計画時点で未証明の事項

- IntelliJ の実行設定 UI、プロセス起動、コンソール遷移は未実装なため未検証です。
- CLI の実測と CI の検証は Dafny 4.11.0 が対象です。Dafny 4.0 の basename オプションは文書で確認しましたが、その他の 4.x バージョンは未検証です。
- Build と Run の実測は Python ターゲットだけです。他のターゲットは Dafny 側の外部ツールチェーンに依存するため、今回のプラグイン検証マトリクスには追加しません。
- 計画作成環境には `control-ui` skill がないため、実装後の IDE 操作は `./gradlew runIde` を使う明示的な実機手順で確認します。
