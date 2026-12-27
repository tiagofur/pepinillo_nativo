/** The slice of the sign-in SDKs that AuthPanel loads at run time. */
declare const google: {
	accounts: {
		id: {
			initialize(config: {
				client_id: string;
				callback: (response: { credential?: string }) => void | Promise<void>;
			}): void;
			renderButton(parent: HTMLElement, options: Record<string, string>): void;
		};
	};
};

declare const AppleID: {
	auth: {
		init(config: {
			clientId: string;
			scope: string;
			responseType: string;
			nonce: string;
			usePopup: boolean;
		}): void | Promise<void>;
		signIn(): Promise<{ authorization?: { id_token?: string } }>;
	};
};
