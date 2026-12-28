# 代码签名 · Code Signing

## 当前状态

同聆屿（Resonant Fennec，原 LMTF）的 Windows 构建**正在申请** [SignPath Foundation](https://signpath.org/) 的免费开源代码签名。

- 已签名的构建会在 Release 说明里标注；
- 在此之前发布的构建未签名，Windows SmartScreen 可能提示「未知发布者」，点「更多信息 → 仍要运行」即可（同一个 exe 只需放行一次）。

## 原则

- 只有 **GitHub Actions 从本仓库公开源码构建** 的产物才会送去签名；
- 本地构建、手动上传的二进制**不会**被签名；
- 签名后的文件不修改、不重打包，校验值随 Release 一起发布（`SHA256SUMS.txt`）。

## 启用步骤（批准后）

1. 在 SignPath 后台创建 project `LMTF`、signing policy（例如 `release-signing`）、artifact configuration（zip / msi）；
2. 在仓库 Secrets 里配置 `SIGNPATH_API_TOKEN`、`SIGNPATH_ORGANIZATION_ID`；
3. 把下面的任务追加到 `.github/workflows/build-desktop.yml` 的 Windows job 末尾；
4. 打 tag 发版，确认 Release 附件带有 `SignPath Foundation` 的签名。

```yaml
# 追加在 build-desktop.yml 的 Windows 步骤之后（尚未启用）
      - name: Upload unsigned Windows package
        if: runner.os == 'Windows'
        uses: actions/upload-artifact@v4
        with:
          name: unsigned-windows
          path: build/compose/binaries/main/app

      - name: Submit signing request to SignPath
        if: runner.os == 'Windows' && startsWith(github.ref, 'refs/tags/v')
        id: sign
        uses: signpath/github-action-submit-signing-request@v1
        with:
          api-token: ${{ secrets.SIGNPATH_API_TOKEN }}
          organization-id: ${{ secrets.SIGNPATH_ORGANIZATION_ID }}
          project-slug: 'LMTF'
          signing-policy-slug: 'release-signing'
          artifact-configuration-slug: 'zip'
          github-artifact-id: ${{ steps.upload.outputs.artifact-id }}
          wait-for-completion: true
          output-artifact-directory: signed

      - name: Upload signed artifact
        if: runner.os == 'Windows' && startsWith(github.ref, 'refs/tags/v')
        uses: actions/upload-artifact@v4
        with:
          name: signed-windows
          path: signed
```

> 具体参数（`artifact-configuration-slug`、策略名）以 SignPath 后台实际创建的名称为准；上面的 action 版本与字段名以 <https://github.com/signpath/github-action-submit-signing-request> 当前文档为准。

## 用户侧验证

下载后可以在 PowerShell 里检查签名：

```powershell
Get-AuthenticodeSignature .\ResonantFennec.exe | Format-List Status, SignerCertificate
# 或
signtool verify /pa /v .\ResonantFennec.exe
```

签名者为 **SignPath Foundation**。
