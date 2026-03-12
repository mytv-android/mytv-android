#!/usr/bin/env python3
"""
检测 libs.versions.toml 中哪些依赖可以升级到新版本
"""

import re
import requests
import xml.etree.ElementTree as ET
from pathlib import Path
from dataclasses import dataclass
from typing import Optional
from concurrent.futures import ThreadPoolExecutor, as_completed
import time


@dataclass
class Dependency:
    """依赖信息"""
    name: str  # toml中的键名
    group: str
    artifact: str
    current_version: str
    ref_name: Optional[str] = None  # 如果是通过version.ref引用的


@dataclass
class VersionInfo:
    """版本信息"""
    dependency: Dependency
    latest_version: Optional[str] = None
    latest_stable_version: Optional[str] = None  # 最新稳定版本（纯数字和.）
    error: Optional[str] = None


def parse_toml_versions(content: str) -> dict[str, str]:
    """解析 [versions] 部分"""
    versions = {}
    in_versions = False
    for line in content.split('\n'):
        line = line.strip()
        if line == '[versions]':
            in_versions = True
            continue
        if line.startswith('[') and in_versions:
            break
        if in_versions and '=' in line:
            key, value = line.split('=', 1)
            key = key.strip()
            value = value.strip().strip('"')
            versions[key] = value
    return versions


def parse_toml_libraries(content: str, versions: dict[str, str]) -> list[Dependency]:
    """解析 [libraries] 部分"""
    dependencies = []
    in_libraries = False
    
    # 匹配 library 定义的正则
    # 格式1: name = { group = "xxx", name = "yyy", version.ref = "zzz" }
    # 格式2: name = { module = "xxx:yyy", version.ref = "zzz" }
    # 格式3: name = { module = "xxx:yyy", version = "zzz" }
    
    pattern_ref = re.compile(
        r'(\S+)\s*=\s*\{\s*(?:group\s*=\s*"([^"]+)"\s*,\s*name\s*=\s*"([^"]+)"|module\s*=\s*"([^"]+)")\s*,\s*version\.ref\s*=\s*"([^"]+)"\s*\}'
    )
    pattern_version = re.compile(
        r'(\S+)\s*=\s*\{\s*(?:group\s*=\s*"([^"]+)"\s*,\s*name\s*=\s*"([^"]+)"|module\s*=\s*"([^"]+)")\s*,\s*version\s*=\s*"([^"]+)"\s*\}'
    )
    # 没有版本的库（通过BOM管理）
    pattern_no_version = re.compile(
        r'(\S+)\s*=\s*\{\s*(?:group\s*=\s*"([^"]+)"\s*,\s*name\s*=\s*"([^"]+)"|module\s*=\s*"([^"]+)")\s*\}'
    )
    
    for line in content.split('\n'):
        line = line.strip()
        if line == '[libraries]':
            in_libraries = True
            continue
        if line.startswith('[') and in_libraries:
            break
            
        if in_libraries:
            # 尝试匹配 version.ref 格式
            match = pattern_ref.match(line)
            if match:
                name = match.group(1)
                group = match.group(2) or ''
                artifact = match.group(3) or ''
                if not group:  # module 格式
                    module = match.group(4)
                    group, artifact = module.split(':', 1)
                ref_name = match.group(5)
                current_version = versions.get(ref_name, '')
                dependencies.append(Dependency(name, group, artifact, current_version, ref_name))
                continue
            
            # 尝试匹配 version 格式
            match = pattern_version.match(line)
            if match:
                name = match.group(1)
                group = match.group(2) or ''
                artifact = match.group(3) or ''
                if not group:  # module 格式
                    module = match.group(4)
                    group, artifact = module.split(':', 1)
                version = match.group(5)
                dependencies.append(Dependency(name, group, artifact, version))
                continue
    
    return dependencies


def parse_toml_plugins(content: str, versions: dict[str, str]) -> list[Dependency]:
    """解析 [plugins] 部分"""
    dependencies = []
    in_plugins = False
    
    # 格式: name = { id = "xxx", version.ref = "yyy" }
    # 或: name = { id = "xxx", version = "yyy" }
    pattern_ref = re.compile(r'(\S+)\s*=\s*\{\s*id\s*=\s*"([^"]+)"\s*,\s*version\.ref\s*=\s*"([^"]+)"\s*\}')
    pattern_version = re.compile(r'(\S+)\s*=\s*\{\s*id\s*=\s*"([^"]+)"\s*,\s*version\s*=\s*"([^"]+)"\s*\}')
    
    for line in content.split('\n'):
        line = line.strip()
        if line == '[plugins]':
            in_plugins = True
            continue
        if line.startswith('[') and in_plugins:
            break
            
        if in_plugins:
            match = pattern_ref.match(line)
            if match:
                name = match.group(1)
                plugin_id = match.group(2)
                ref_name = match.group(3)
                current_version = versions.get(ref_name, '')
                # 插件ID通常包含group，需要解析
                if ':' in plugin_id:
                    group, artifact = plugin_id.split(':', 1)
                else:
                    # 对于插件，group和artifact需要特殊处理
                    group, artifact = parse_plugin_id(plugin_id)
                dependencies.append(Dependency(name, group, artifact, current_version, ref_name))
                continue
            
            match = pattern_version.match(line)
            if match:
                name = match.group(1)
                plugin_id = match.group(2)
                version = match.group(3)
                if ':' in plugin_id:
                    group, artifact = plugin_id.split(':', 1)
                else:
                    group, artifact = parse_plugin_id(plugin_id)
                dependencies.append(Dependency(name, group, artifact, version))
    
    return dependencies


def parse_plugin_id(plugin_id: str) -> tuple[str, str]:
    """解析插件ID为group和artifact"""
    # 常见插件ID映射
    plugin_mappings = {
        'com.android.application': ('com.android.tools.build', 'gradle'),
        'com.android.library': ('com.android.tools.build', 'gradle'),
        'org.jetbrains.kotlin.plugin.compose': ('org.jetbrains.kotlin', 'kotlin-gradle-plugin'),
        'org.jetbrains.kotlin.plugin.serialization': ('org.jetbrains.kotlin', 'kotlin-gradle-plugin'),
        'com.google.devtools.ksp': ('com.google.devtools.ksp', 'com.google.devtools.ksp.gradle.plugin'),
        'io.sentry.android.gradle': ('io.sentry', 'sentry-android-gradle-plugin'),
    }
    
    if plugin_id in plugin_mappings:
        return plugin_mappings[plugin_id]
    
    # 默认处理：将点号分隔的ID转换为group:artifact格式
    parts = plugin_id.split('.')
    if len(parts) >= 2:
        group = '.'.join(parts[:-1])
        artifact = parts[-1]
        return group, artifact
    return plugin_id, plugin_id


def parse_repositories(content: str) -> list[str]:
    """解析 settings.gradle.kts 中的仓库配置"""
    repositories = []
    
    # 匹配仓库URL
    maven_pattern = re.compile(r'maven\s*\{\s*url\s*=\s*uri\("([^"]+)"\)\s*\}')
    
    # 预定义仓库
    if 'google()' in content:
        repositories.append('https://maven.google.com')
    if 'mavenCentral()' in content:
        repositories.append('https://repo1.maven.org/maven2')
    if 'gradlePluginPortal()' in content:
        repositories.append('https://plugins.gradle.org/m2')
    
    # 自定义Maven仓库
    for match in maven_pattern.finditer(content):
        url = match.group(1)
        if url not in repositories:
            repositories.append(url)
    
    return repositories


def is_stable_version(version: str) -> bool:
    """判断是否为稳定版本（纯数字和.组成）"""
    if not version:
        return False
    # 移除可能的 'v' 前缀
    v = version.lstrip('vV')
    # 稳定版本应该只包含数字和点
    return bool(re.match(r'^[0-9]+(\.[0-9]+)*$', v))


def get_latest_version_from_maven(group: str, artifact: str, repositories: list[str]) -> tuple[Optional[str], Optional[str]]:
    """从Maven仓库获取最新版本和最新稳定版本
    
    返回: (最新版本, 最新稳定版本)
    """
    group_path = group.replace('.', '/')
    
    # 添加备用仓库
    fallback_repos = {
        'maven.aliyun.com': [
            'https://repo1.maven.org/maven2',
            'https://maven.google.com',
        ],
    }
    
    expanded_repos = []
    for repo in repositories:
        expanded_repos.append(repo)
        # 为阿里云镜像添加原始仓库作为备用
        if 'aliyun.com' in repo:
            expanded_repos.extend(fallback_repos.get('maven.aliyun.com', []))
    
    # 去重并优先使用原始仓库
    seen = set()
    final_repos = []
    for repo in expanded_repos:
        if repo not in seen:
            seen.add(repo)
            final_repos.append(repo)
    
    # 优先使用 Google Maven 获取 Android 相关依赖
    if group.startswith('androidx.') or group.startswith('com.google.android'):
        final_repos.insert(0, 'https://maven.google.com')
    
    for repo in final_repos:
        # 跳过 jitpack，它不支持 maven-metadata.xml
        if 'jitpack.io' in repo:
            continue
            
        url = f"{repo.rstrip('/')}/{group_path}/{artifact}/maven-metadata.xml"
        
        try:
            headers = {
                'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36',
                'Accept': 'application/xml, text/xml, */*',
            }
            response = requests.get(url, headers=headers, timeout=15)
            if response.status_code == 200:
                root = ET.fromstring(response.content)
                
                # 获取所有版本
                all_versions = [v.text for v in root.findall('.//version') if v.text]
                
                if not all_versions:
                    continue
                
                # 获取最新版本（优先使用 latest 标签，否则取最后一个）
                latest = root.findtext('versioning/latest')
                if not latest:
                    latest = all_versions[-1]
                
                # 获取最新稳定版本（纯数字和.）
                stable_versions = [v for v in all_versions if is_stable_version(v)]
                latest_stable = stable_versions[-1] if stable_versions else None
                
                # 如果 release 标签存在且是稳定版本，优先使用
                release = root.findtext('versioning/release')
                if release and is_stable_version(release):
                    latest_stable = release
                
                return latest, latest_stable
                    
        except requests.RequestException:
            continue
        except ET.ParseError:
            continue
    
    return None, None


def compare_versions(v1: str, v2: str) -> int:
    """比较两个版本号，返回 -1, 0, 1"""
    if not v1 or not v2:
        return 0
    
    def normalize(v):
        # 移除常见前缀
        v = re.sub(r'^[vV]', '', v)
        # 处理 alpha, beta, rc 等预发布版本
        v = v.replace('-alpha', '.-alpha.').replace('-beta', '.-beta.').replace('-rc', '.-rc.')
        v = v.replace('-RELEASE', '').replace('.RELEASE', '')
        parts = []
        for p in re.split(r'[.\-]', v):
            if p.isdigit():
                parts.append(int(p))
            elif p:
                # 处理 alpha1, beta2 等格式
                match = re.match(r'(alpha|beta|rc)(\d*)', p, re.I)
                if match:
                    parts.append(-1 if match.group(1).lower() == 'alpha' else 
                                -2 if match.group(1).lower() == 'beta' else -3)
                    if match.group(2):
                        parts.append(int(match.group(2)))
                else:
                    parts.append(p)
        return parts
    
    parts1 = normalize(v1)
    parts2 = normalize(v2)
    
    # 补齐长度
    max_len = max(len(parts1), len(parts2))
    parts1.extend([0] * (max_len - len(parts1)))
    parts2.extend([0] * (max_len - len(parts2)))
    
    for p1, p2 in zip(parts1, parts2):
        if isinstance(p1, int) and isinstance(p2, int):
            if p1 < p2:
                return -1
            elif p1 > p2:
                return 1
        else:
            # 字符串比较
            if str(p1) < str(p2):
                return -1
            elif str(p1) > str(p2):
                return 1
    
    return 0


def check_dependency(dep: Dependency, repositories: list[str]) -> VersionInfo:
    """检查单个依赖的版本更新"""
    latest, latest_stable = get_latest_version_from_maven(dep.group, dep.artifact, repositories)
    
    if latest is None:
        return VersionInfo(dep, None, None, "无法获取版本信息")
    
    return VersionInfo(dep, latest, latest_stable, None)


def main():
    # 读取文件
    toml_path = Path(__file__).parent / 'gradle' / 'libs.versions.toml'
    settings_path = Path(__file__).parent / 'settings.gradle.kts'
    
    toml_content = toml_path.read_text(encoding='utf-8')
    settings_content = settings_path.read_text(encoding='utf-8')
    
    # 解析版本和依赖
    versions = parse_toml_versions(toml_content)
    libraries = parse_toml_libraries(toml_content, versions)
    plugins = parse_toml_plugins(toml_content, versions)
    
    # 合并所有依赖
    all_deps = libraries + plugins
    
    # 过滤掉没有版本的依赖（通过BOM管理的）
    all_deps = [d for d in all_deps if d.current_version]
    
    # 解析仓库
    repositories = parse_repositories(settings_content)
    
    print(f"📦 共发现 {len(all_deps)} 个依赖需要检查")
    print(f"📚 使用仓库: {', '.join(repositories)}")
    print("=" * 80)
    
    # 并发检查版本
    results: list[VersionInfo] = []
    
    with ThreadPoolExecutor(max_workers=5) as executor:
        future_to_dep = {executor.submit(check_dependency, dep, repositories): dep for dep in all_deps}
        
        for future in as_completed(future_to_dep):
            result = future.result()
            results.append(result)
    
    # 按原始顺序排序
    dep_order = {d.name: i for i, d in enumerate(all_deps)}
    results.sort(key=lambda r: dep_order.get(r.dependency.name, 999))
    
    # 输出结果
    updatable = []
    no_update = []
    errors = []
    
    for result in results:
        dep = result.dependency
        if result.error:
            errors.append(result)
        elif result.latest_version:
            cmp = compare_versions(dep.current_version, result.latest_version)
            if cmp < 0:
                updatable.append(result)
            else:
                no_update.append(result)
        else:
            errors.append(result)
    
    # 打印可更新的依赖
    if updatable:
        print("\n🔄 可升级的依赖:")
        print("-" * 100)
        # 检查是否有稳定版本差异
        has_stable_diff = any(
            r.latest_stable_version and r.latest_stable_version != r.latest_version
            for r in updatable
        )
        
        if has_stable_diff:
            print(f"{'名称':<36} {'当前版本':<16} {'最新版本':<16} {'最新稳定版':<16}")
        else:
            print(f"{'名称':<40} {'当前版本':<20} {'最新版本':<20}")
        print("-" * 100)
        
        for result in updatable:
            dep = result.dependency
            # 如果最新版本和最新稳定版本不同，显示两列
            if has_stable_diff and result.latest_stable_version and result.latest_stable_version != result.latest_version:
                print(f"{dep.name:<36} {dep.current_version:<16} {result.latest_version:<16} {result.latest_stable_version:<16}")
            else:
                print(f"{dep.name:<40} {dep.current_version:<20} {result.latest_version:<20}")
        
        print("-" * 100)
        print(f"共 {len(updatable)} 个依赖可升级")
    
    # 打印无需更新的依赖
    if no_update:
        print(f"\n✅ 已是最新版本 ({len(no_update)} 个):")
        for result in no_update[:5]:  # 只显示前5个
            dep = result.dependency
            print(f"  {dep.name}: {dep.current_version}")
        if len(no_update) > 5:
            print(f"  ... 还有 {len(no_update) - 5} 个")
    
    # 打印错误
    if errors:
        print(f"\n⚠️ 无法检查的依赖 ({len(errors)} 个):")
        for result in errors:
            dep = result.dependency
            print(f"  {dep.name}: {dep.group}:{dep.artifact} - {result.error}")
    
    # 生成更新建议
    if updatable:
        print("\n" + "=" * 100)
        print("📝 建议更新 libs.versions.toml 中的以下版本:")
        print("-" * 100)
        
        # 合并相同的版本引用
        version_updates: dict[str, tuple[str, str, str, list[str]]] = {}  # ref_name -> (current, latest, latest_stable, [dep_names])
        for result in updatable:
            dep = result.dependency
            key = dep.ref_name if dep.ref_name else dep.name
            if key not in version_updates:
                version_updates[key] = (dep.current_version, result.latest_version, result.latest_stable_version or result.latest_version, [])
            version_updates[key][3].append(dep.name)
        
        for key, (current, latest, latest_stable, names) in version_updates.items():
            # 优先推荐稳定版本
            recommended = latest_stable if is_stable_version(latest_stable) else latest
            note = ""
            if latest != latest_stable and is_stable_version(latest_stable):
                note = f"  # 当前: {current}, 最新: {latest} (推荐稳定版)"
            else:
                note = f"  # 当前: {current}"
            
            if len(names) > 1:
                print(f"  {key} = \"{recommended}\"{note} (影响 {len(names)} 个库)")
            else:
                print(f"  {key} = \"{recommended}\"{note}")


if __name__ == '__main__':
    main()