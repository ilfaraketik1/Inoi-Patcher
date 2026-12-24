export type ProfileId = "mesa" | "r54";

export interface PropEntry {
  key: string;
  value: string;
}

export interface ProfileSummary {
  id: ProfileId;
  title: string;
  repo: string;
  repoUrl: string;
  releaseTag: string;
  zipName: string;
  propFile: string;
  props: PropEntry[];
  propRaw: string;
  fileContextsAddRaw: string;
  metadata: Record<string, unknown> | null;
  cached: boolean;
  cachedFileCount: number;
  cachedFiles: string[];
}

export interface ToolStatus {
  name: string;
  available: boolean;
}

export interface AppInfo {
  appName: string;
  packageId: string;
  profiles: Record<ProfileId, ProfileSummary>;
  tools: ToolStatus[];
  compressors: string[];
}

export interface ImageHeaderInfo {
  isSparse: boolean;
  fs: "erofs" | "ext4" | "unknown";
  size: number;
}

export interface PatchResult {
  jobId: string;
  profile: ProfileId;
  outputName: string;
  inputFormat: "erofs" | "ext4";
  outputFormat: "erofs" | "ext4";
  inputWasSparse: boolean;
  outputSparse: boolean;
  inputSize: number;
  outputSize: number;
  overlaidCount: number;
  propsReplaced: number;
  propsAppended: number;
  selinuxRulesAdded: number;
}
